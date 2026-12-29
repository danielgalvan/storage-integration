import { useEffect, useState, useRef } from 'react'
import {
  ArrowUpRight,
  BookOpen,
  Braces,
  Check,
  CircleCheck,
  CircleDashed,
  ClipboardCopy,
  CodeXml,
  Copy,
  Eraser,
  Eye,
  FileUp,
  ListStart,
  Loader2,
  Send,
  Trash2,
} from 'lucide-react'
import { Field, FilePicker, Settings } from './Form'
import Preview from './Preview'
import Result from './Result'
import {
  baseUrl,
  callApi,
  lookupStorage,
  loadTestKey,
  testSession,
} from './api'
import {
  defaultLimit,
  emptyContext,
  attachmentFields,
  emptyFile,
  checkContext,
  makePayload,
  parseJson,
  inspect,
  readFile,
  sizeLabel,
} from './payload'

const tabs = [
  ['Base64', CodeXml],
  ['Arquivo local', FileUp],
  ['JSON', Braces],
]

function Indicator({ label, value }) {
  return (
    <span
      title={
        label +
        ' · ' +
        (value == null
          ? 'Não verificado'
          : value
            ? 'Disponível'
            : 'Indisponível')
      }
    >
      <i className={value == null ? '' : value ? 'up' : 'down'} />
      {label}
      <span className="sr">
        {value == null
          ? 'Não verificado'
          : value
            ? 'Disponível'
            : 'Indisponível'}
      </span>
    </span>
  )
}

export default function App() {
  const [url, setUrl] = useState(
    import.meta.env.VITE_API_URL || 'http://127.0.0.1:8082',
  )
  const [keyValue, setSecret] = useState(null)
  const secret = keyValue ?? ''
  useEffect(() => {
    if (
      import.meta.env.DEV &&
      import.meta.env.MODE === 'development' &&
      keyValue === null
    ) {
      // Editar a chave ou a URL tem prioridade sobre uma resposta ainda em trânsito.
      loadTestKey(url).then((key) => setSecret((current) => current ?? key))
    }
  }, [url, keyValue])
  const [status, setStatus] = useState({})
  const [context, setContext] = useState(emptyContext)
  const [mode, setMode] = useState(0)
  const [destination, setDestination] = useState(null)
  const [lookupError, setLookupError] = useState('')
  const [persist, setPersist] = useState(false)
  const [manual, setManual] = useState(emptyFile)
  const [local, setLocal] = useState(emptyFile)
  const [raw, setRaw] = useState('')
  const needsLookup =
    mode !== 2 && !destination && !context.panelCode && context.viewCode && context.attribute
  const endpoint =
    '/api/v1/storage/' +
    (needsLookup
      ? 'lookup'
      : destination || (mode === 2 && /"fk"\s*:/.test(raw))
        ? 'attachments'
        : 'upload')
  const [checked, setChecked] = useState(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState('')
  const [result, setResult] = useState(null)
  const [preview, setPreview] = useState(null)
  const [copied, setCopied] = useState(false)
  const timer = useRef()
  const lock = useRef(false)
  const file = mode === 0 ? manual : local
  const max = status.max || defaultLimit
  let docs = ''
  try {
    docs = baseUrl(url) + '/swagger-ui.html'
  } catch {
    /* Campo em edição. */
  }

  function clearFeedback() {
    setError('')
    setChecked(null)
    setResult(null)
  }
  function edit(key, value) {
    clearFeedback()
    setManual({ ...manual, [key]: value })
  }
  function clearDestination() {
    setDestination(null)
    setLookupError('')
    setPersist(false)
    setContext(({ viewCode, attribute }) => ({
      ...emptyContext,
      viewCode,
      attribute,
    }))
    setResult(null)
  }
  function lookup() {
    action('lookup', async () => {
      clearDestination()
      clearFeedback()
      try {
        const data = {
          viewCode: Number(context.viewCode),
          attribute: context.attribute,
        }
        checkContext(data)
        const res = await lookupStorage(url, secret, data)
        if (!res.ok) throw Error(res.data.message)
        setDestination(res.data)
      } catch (err) {
        setLookupError(err.message)
      }
    })
  }
  function reset() {
    clearDestination()
    clearFeedback()
    setManual(emptyFile)
    setLocal(emptyFile)
    setRaw('')
    setContext(emptyContext)
    setMode(0)
  }
  async function copy(value) {
    try {
      await navigator.clipboard.writeText(value)
      setCopied(true)
      clearTimeout(timer.current)
      timer.current = setTimeout(() => setCopied(false), 1600)
    } catch {
      setError(
        'Não foi possível copiar. Verifique a permissão da área de transferência.',
      )
    }
  }
  function payload() {
    if (mode === 2) return parseJson(raw)
    const data = makePayload(file, context)
    if (persist) return { ...data, ...attachmentFields(context, destination) }
    return data
  }
  function validate(data, show = false) {
    const validation = inspect(data, max, show)
    setChecked({ size: validation.size })
    if (show) {
      if (validation.type === 'text/plain')
        throw Error('Prévia disponível apenas para PDFs e imagens.')
      setPreview(validation)
    }
  }
  async function action(kind, fn) {
    if (lock.current) return
    lock.current = true
    setBusy(kind)
    setError('')
    try {
      await fn()
    } catch (err) {
      setError(err.message)
    } finally {
      setBusy('')
      lock.current = false
    }
  }
  function connect() {
    action('connect', async () => {
      setStatus({ busy: true })
      try {
        const res = await callApi(url, secret)
        setStatus({
          backend: true,
          tasy: res.ok ? res.data.tasyReachable : null,
          canTest: res.ok && res.data.sessionTestAvailable,
          max: res.data.maxFileBytes,
          note:
            res.ok && res.data.tasyEnabled === false
              ? 'API disponível. Tasy desativado neste ambiente.'
              : res.ok
                ? res.data.tasyReachable
                  ? 'API e Tasy acessíveis.'
                  : 'API disponível. Tasy não respondeu.'
                : res.data.message,
          error: !res.ok || res.data.tasyReachable === false,
        })
      } catch (e) {
        setStatus({
          backend: secret && url ? false : null,
          note: e.message,
          error: true,
        })
      }
    })
  }
  function checkSession() {
    action('session', async () => {
      setStatus((s) => ({ ...s, checking: true, note: '' }))
      try {
        const res = await testSession(url, secret)
        const authenticated = res.ok && res.data.authenticated === true
        setStatus((s) => ({
          ...s,
          checking: false,
          error: !authenticated,
          tasy: authenticated || s.tasy,
          note: authenticated
            ? 'Sessão técnica autenticada no Tasy.'
            : res.data.message || 'Sessão não confirmada.',
        }))
      } catch (e) {
        setStatus((s) => ({
          ...s,
          checking: false,
          error: true,
          note: e.message,
        }))
      }
    })
  }
  function send() {
    action('upload', async () => {
      setResult(null)
      const data = payload()
      checkContext(data)
      validate(data)
      if (
        data.fk != null &&
        !window.confirm(
          'Incluir o anexo no registro vinculado no Tasy? Essa ação grava um novo registro.',
        )
      )
        return
      const res = await callApi(url, secret, data)
      setResult(res)
      setStatus((s) => ({
        ...s,
        backend: true,
        tasy: res.ok ? true : s.tasy,
        note: '',
      }))
    })
  }
  function select(item) {
    action('read', async () => {
      clearFeedback()
      setLocal(emptyFile)
      const value = await readFile(item, max)
      validate(value)
      setLocal(value)
    })
  }
  const hasContent = Boolean(mode === 2 ? raw : file.base64)
  return (
    <>
      <header>
        <div className="wrap row">
          <div className="brand">
            <img src="/mark.svg" alt="" />
            Tasy Storage <span>API v1</span>
          </div>
          <div className="health">
            <Indicator label="Backend" value={status.backend} />
            <Indicator label="Tasy" value={status.tasy} />
            <a href={docs || undefined} target="_blank" rel="noreferrer">
              <BookOpen />
              Swagger
              <ArrowUpRight />
            </a>
          </div>
        </div>
      </header>
      <main className="wrap">
        <div className="intro row">
          <div>
            <h1>Teste de upload</h1>
            <p>Valide e envie um arquivo para o Storage do Tasy.</p>
          </div>
          <button
            className="endpoint"
            title="Copiar endpoint"
            onClick={() => action('copy', () => copy(baseUrl(url) + endpoint))}
          >
            <b>POST</b>
            <code>{endpoint}</code>
            <Copy />
          </button>
        </div>
        <fieldset disabled={Boolean(busy)} className="layout">
          <Settings
            url={url}
            setUrl={(v) => {
              clearDestination()
              setUrl(v)
              setSecret('')
              setStatus({})
              clearFeedback()
            }}
            secret={secret}
            setSecret={(v) => {
              clearDestination()
              setSecret(v)
              setStatus({})
            }}
            status={status}
            connect={connect}
            checkSession={checkSession}
            context={context}
            lookup={lookup}
            destination={destination}
            lookupError={lookupError}
            searching={busy === 'lookup'}
            persist={persist}
            togglePersist={(v) => {
              setPersist(v)
              setResult(null)
            }}
            json={mode === 2}
            update={(k, v) => {
              if (k === 'viewCode' || k === 'attribute') {
                clearDestination()
                setContext({
                  ...emptyContext,
                  viewCode: context.viewCode,
                  attribute: context.attribute,
                  [k]: v,
                })
              } else setContext({ ...context, [k]: v })
              setResult(null)
            }}
          />
          <div className="workspace">
            <section className="card">
              <div className="tabs row">
                <div role="tablist" aria-label="Origem do conteúdo">
                  {tabs.map(([title, Icon], i) => (
                    <button
                      role="tab"
                      key={title}
                      aria-selected={mode === i}
                      onClick={() => {
                        if (i === 2 || mode === 2) clearDestination()
                        setMode(i)
                        clearFeedback()
                      }}
                    >
                      <Icon />
                      {title}
                    </button>
                  ))}
                </div>
                <small>Até {sizeLabel(max)}</small>
              </div>
              <div className="editor" role="tabpanel">
                {mode === 0 && (
                  <>
                    <div className="pair">
                      <Field
                        label="Nome do arquivo"
                        placeholder="documento.pdf"
                        value={manual.fileName}
                        onChange={(e) => edit('fileName', e.target.value)}
                      />
                      <Field
                        label="Tipo MIME"
                        placeholder="application/pdf"
                        value={manual.contentType}
                        onChange={(e) => edit('contentType', e.target.value)}
                      />
                    </div>
                    <div>
                      <div className="row editor-label">
                        <label htmlFor="base64">Conteúdo Base64</label>
                        <button
                          className="text"
                          disabled={!hasContent}
                          onClick={() => edit('base64', '')}
                        >
                          <Eraser />
                          Limpar
                        </button>
                      </div>
                      <textarea
                        id="base64"
                        value={manual.base64}
                        spellCheck={false}
                        autoComplete="off"
                        onChange={(e) => edit('base64', e.target.value)}
                        placeholder="Cole o Base64 aqui, com ou sem o prefixo data:…;base64,"
                      />
                    </div>
                  </>
                )}
                {mode === 1 && <FilePicker value={local} select={select} />}
                {mode === 2 && (
                  <div>
                    <div className="row editor-label">
                      <label htmlFor="json">JSON da requisição</label>
                      <button
                        className="text"
                        onClick={() =>
                          action('format', () =>
                            setRaw(JSON.stringify(parseJson(raw), null, 2)),
                          )
                        }
                      >
                        <ListStart />
                        Formatar JSON
                      </button>
                    </div>
                    <textarea
                      id="json"
                      spellCheck={false}
                      autoComplete="off"
                      value={raw}
                      onChange={(e) => {
                        clearFeedback()
                        setRaw(e.target.value)
                      }}
                      placeholder="Cole o JSON completo da requisição aqui."
                    />
                  </div>
                )}
                <div className="row validation">
                  {checked ? (
                    <span className="good">
                      <CircleCheck />
                      Conteúdo válido · {sizeLabel(checked.size)}
                    </span>
                  ) : (
                    <span>
                      <CircleDashed />
                      Aguardando validação
                    </span>
                  )}
                  <div>
                    <button
                      disabled={!hasContent}
                      className="text"
                      onClick={() =>
                        action('copy', () => copy(payload().base64))
                      }
                    >
                      <Copy />
                      Copiar Base64
                    </button>
                    <button
                      disabled={!hasContent || Boolean(destination && !persist)}
                      className="text"
                      onClick={() =>
                        action('copy', () =>
                          copy(JSON.stringify(payload(), null, 2)),
                        )
                      }
                    >
                      <ClipboardCopy />
                      Copiar JSON
                    </button>
                  </div>
                </div>
                {error && (
                  <p className="bad" role="alert">
                    {error}
                  </p>
                )}
              </div>
              <div className="actions row">
                <button
                  onClick={() => action('validate', () => validate(payload()))}
                >
                  <CircleCheck />
                  Validar
                </button>
                <button
                  disabled={!hasContent}
                  onClick={() =>
                    action('preview', () => validate(payload(), true))
                  }
                >
                  <Eye />
                  Visualizar
                </button>
                <button
                  className="primary"
                  disabled={Boolean(destination && !persist)}
                  onClick={needsLookup ? lookup : send}
                >
                  {busy === 'upload' ? (
                    <>
                      <Loader2 className="spin" />
                      Enviando…
                    </>
                  ) : (
                    <>
                      <Send />
                      {needsLookup
                        ? 'Consultar destino'
                        : endpoint.endsWith('/attachments')
                          ? 'Incluir anexo no Tasy'
                          : 'Enviar ao Storage'}
                    </>
                  )}
                </button>
              </div>
            </section>
            <Result result={result} copy={copy} loading={busy === 'upload'} />
            <button className="text reset" onClick={reset}>
              <Trash2 />
              Limpar formulário
            </button>
          </div>
        </fieldset>
      </main>
      {preview && <Preview value={preview} onClose={() => setPreview(null)} />}
      {copied && (
        <div className="toast" role="status">
          <Check />
          Copiado
        </div>
      )}
    </>
  )
}
