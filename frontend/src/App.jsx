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
  LockKeyhole,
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
  validateFields,
} from './api'
import {
  defaultLimit,
  detectType,
  completedFileName,
  emptyContext,
  attachmentFields,
  attachmentValidation,
  selectedFkAttribute,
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
  const storageReady = Boolean(
    destination?.storageValid && destination.storageName?.trim(),
  )
  const endpoint =
    '/api/v1/storage/' +
    (!storageReady ? 'lookup' : persist ? 'attachments' : 'upload')
  const [checked, setChecked] = useState(null)
  const [error, setError] = useState('')
  const [fieldErrors, setFieldErrors] = useState({})
  const [fieldCheck, setFieldCheck] = useState('')
  const [fieldCheckError, setFieldCheckError] = useState(false)
  const [busy, setBusy] = useState('')
  const [result, setResult] = useState(null)
  const [preview, setPreview] = useState(null)
  const [copied, setCopied] = useState(false)
  const [confirmOpen, setConfirmOpen] = useState(false)
  const pendingUpload = useRef(null)
  const confirmDialog = useRef(null)
  const timer = useRef()
  const lock = useRef(false)
  const file = mode === 0 ? manual : local
  const max = status.max || defaultLimit
  useEffect(() => {
    const dialog = confirmDialog.current
    if (!dialog) return
    if (confirmOpen && !dialog.open) dialog.showModal()
    if (!confirmOpen && dialog.open) dialog.close()
  }, [confirmOpen])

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
    setManual(emptyFile)
    setLocal(emptyFile)
    setRaw('')
    setMode(0)
    setPreview(null)
    clearFeedback()
    setFieldErrors({})
    setFieldCheck('')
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
    setContext(emptyContext)
  }
  async function checkReferences(data) {
    const { base64, fileName, contentType, ...fields } = data
    const res = await validateFields(url, secret, fields)
    if (!res.ok) throw Error(res.data.message)
    const errors = {}
    for (const [name, message] of Object.entries(res.data.fieldErrors || {})) {
      errors[name === selectedFkAttribute(context, destination) ? 'fk' : 'additionalFields.' + name] = message
    }
    setFieldErrors(errors)
    setFieldCheckError(!res.data.valid)
    setFieldCheck(res.data.valid ? 'Referências conferidas no Oracle.' : 'Revise os campos destacados.')
    if (!res.data.valid) throw Error('Corrija as referências destacadas antes de enviar.')
  }
  function testFields() {
    action('fields', async () => {
      const errors = attachmentValidation(context, destination)
      setFieldErrors(errors)
      if (Object.keys(errors).length) {
        setFieldCheckError(true)
        setFieldCheck('Revise os campos destacados.')
        return
      }
      await checkReferences({
        viewCode: Number(context.viewCode),
        attribute: context.attribute,
        ...attachmentFields(context, destination),
      })
    })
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
    if (!storageReady)
      throw Error('Busque um Storage válido antes de continuar.')
    if (mode === 2) {
      setFieldErrors({})
      const data = parseJson(raw)
      const panels = destination.panelCodes?.length
        ? destination.panelCodes
        : destination.panelCode
          ? [destination.panelCode]
          : []
      const fkCandidates = destination.fkCandidates || []
      if (
        data.viewCode !== Number(context.viewCode) ||
        data.attribute !== context.attribute ||
        (data.panelCode != null && !panels.includes(data.panelCode)) ||
        (data.fk != null && fkCandidates.length > 1 && !data.fkAttribute) ||
        (data.fkAttribute != null &&
          fkCandidates.length > 0 &&
          !fkCandidates.some((candidate) => candidate.name === data.fkAttribute))
      ) {
        throw Error(
          'A visão, o atributo e o painel do JSON devem corresponder ao Storage consultado.',
        )
      }
      const autoSelectPanel =
        data.fk != null && (destination.panelCodes?.length || 0) > 1
      if (data.panelCode == null && destination.panelCode && !autoSelectPanel)
        data.panelCode = destination.panelCode
      if (Boolean(data.fk != null) !== persist) {
        throw Error('Confira a opção de vínculo e a FK informada no JSON.')
      }
      return data
    }
    const data = makePayload(file, context)
    if (persist) {
      const errors = attachmentValidation(context, destination)
      setFieldErrors(errors)
      if (Object.keys(errors).length)
        throw Error('Corrija os campos destacados antes de continuar.')
      return { ...data, ...attachmentFields(context, destination) }
    }
    setFieldErrors({})
    if (destination.panelCode) data.panelCode = destination.panelCode
    return data
  }
  function validate(data, show = false) {
    const validation = inspect(data, max, show)
    setChecked({ size: validation.size })
    if (show) {
      if (!['application/pdf', 'image/png', 'image/jpeg', 'image/gif', 'image/webp'].includes(validation.type))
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
      if (data.fk != null) {
        await checkReferences(data)
        pendingUpload.current = data
        setConfirmOpen(true)
        return
      }
      await submit(data)
    })
  }
  async function submit(data) {
    const res = await callApi(url, secret, data)
    setResult(res)
    setStatus((s) => ({
      ...s,
      backend: true,
      tasy: res.ok ? true : s.tasy,
      note: '',
    }))
  }
  function cancelUpload() {
    pendingUpload.current = null
    setConfirmOpen(false)
  }
  function confirmUpload() {
    const data = pendingUpload.current
    pendingUpload.current = null
    setConfirmOpen(false)
    if (data) action('upload', () => submit(data))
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
              setFieldErrors({})
              setFieldCheck('')
              setResult(null)
            }}
            json={mode === 2}
            fieldErrors={fieldErrors}
            fieldCheck={fieldCheck}
            fieldCheckError={fieldCheckError}
            testFields={testFields}
            update={(k, v) => {
              if (k === 'viewCode' || k === 'attribute') {
                clearDestination()
                setContext({
                  ...emptyContext,
                  viewCode: context.viewCode,
                  attribute: context.attribute,
                  [k]: v,
                })
              } else if (k === 'fkAttribute') {
                const previous = selectedFkAttribute(context, destination)
                const fields = { ...context.additionalFields }
                if (previous)
                  fields[previous] = context.fk || fields[previous] || ''
                const nextFk = v ? fields[v] || '' : ''
                setContext({
                  ...context,
                  fkAttribute: v,
                  fk: nextFk,
                  additionalFields: fields,
                })
              } else if (k === 'fk') {
                const selected = selectedFkAttribute(context, destination)
                const fields = { ...context.additionalFields }
                if (selected) delete fields[selected]
                setContext({
                  ...context,
                  fk: v,
                  fkAttribute: context.fkAttribute || selected,
                  additionalFields: fields,
                })
              } else setContext({ ...context, [k]: v })
              setFieldErrors({})
              setFieldCheck('')
              setError('')
              setResult(null)
            }}
          />
          {storageReady ? (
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
                          placeholder="Nome do documento"
                          value={manual.fileName}
                          onBlur={() => setManual(current => ({ ...current, fileName: completedFileName(current) }))}
                          onChange={(e) => edit('fileName', e.target.value)}
                        />
                        <Field
                          label="Formato identificado"
                          placeholder="Cole o Base64 para identificar"
                          value={detectType(manual.base64)}
                          readOnly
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
                        disabled={
                          !hasContent || (!persist && !destination.canUpload)
                        }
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
                    onClick={() =>
                      action('validate', () => validate(payload()))
                    }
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
                    disabled={!persist && !destination.canUpload}
                    onClick={send}
                  >
                    {busy === 'upload' ? (
                      <>
                        <Loader2 className="spin" />
                        Enviando…
                      </>
                    ) : (
                      <>
                        <Send />
                        {endpoint.endsWith('/attachments')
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
          ) : (
            <section className="card locked-upload" role="status">
              {busy === 'lookup' ? (
                <Loader2 className="spin" />
              ) : (
                <LockKeyhole />
              )}
              <h2>
                {busy === 'lookup'
                  ? 'Consultando Storage…'
                  : 'Seleção de arquivos bloqueada'}
              </h2>
              <p>
                {destination
                  ? 'Esse atributo não tem Storage ativo com caminho gravável.'
                  : 'Informe a visão e o atributo e clique em Buscar Storage para liberar o arquivo.'}
              </p>
            </section>
          )}
        </fieldset>
      </main>
      <dialog
        ref={confirmDialog}
        className="confirm-dialog"
        aria-labelledby="confirm-upload-title"
        aria-describedby="confirm-upload-description"
        onCancel={(event) => {
          event.preventDefault()
          cancelUpload()
        }}
      >
        <div className="confirm-heading">
          <span className="confirm-icon" aria-hidden="true">
            <FileUp />
          </span>
          <div>
            <h2 id="confirm-upload-title">Confirmar inclusão no Tasy</h2>
            <p id="confirm-upload-description">
              Incluir o anexo no registro vinculado? Essa ação grava um novo
              registro no Tasy.
            </p>
          </div>
        </div>
        <div className="confirm-actions">
          <button onClick={cancelUpload}>Cancelar</button>
          <button className="primary" onClick={confirmUpload}>
            Confirmar inclusão
          </button>
        </div>
      </dialog>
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



