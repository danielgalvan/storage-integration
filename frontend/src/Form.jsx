import {
  CloudUpload,
  Eye,
  EyeOff,
  FileCheck2,
  Loader2,
  Plug,
  SlidersHorizontal,
  Search,
  Wifi,
} from 'lucide-react'
import { useState } from 'react'
import { sizeLabel } from './payload'

export function Field({ label, optional, children, ...props }) {
  return (
    <label>
      <span>
        {label}
        {optional && <small>Opcional</small>}
      </span>
      {children || <input {...props} />}
    </label>
  )
}

export function Settings({
  url,
  setUrl,
  secret,
  setSecret,
  status,
  connect,
  checkSession,
  context,
  update,
  lookup,
  destination,
  lookupError,
  searching,
  persist,
  togglePersist,
  json,
}) {
  const [visible, toggle] = useState(false)
  return (
    <aside>
      <section className="card settings">
        <h2>
          <span className="icon">
            <Plug />
          </span>
          Conexão
        </h2>
        <Field
          label="URL da API"
          type="url"
          value={url}
          onChange={(e) => setUrl(e.target.value)}
        />
        <Field label="API Key">
          <div className="secret">
            <input
              aria-label="API Key"
              autoComplete="off"
              type={visible ? 'text' : 'password'}
              placeholder="Insira sua chave"
              value={secret}
              onChange={(e) => setSecret(e.target.value)}
            />
            <button
              aria-label={visible ? 'Ocultar chave' : 'Mostrar chave'}
              onClick={() => toggle(!visible)}
            >
              {visible ? <EyeOff /> : <Eye />}
            </button>
          </div>
        </Field>
        <button className="connect" onClick={connect}>
          {status.busy ? <Loader2 className="spin" /> : <Wifi />}Testar conexão
        </button>
        {status.canTest && (
          <button onClick={checkSession}>
            {status.checking && <Loader2 className="spin" />}Testar sessão Tasy
          </button>
        )}
        {status.note && (
          <p className={status.error ? 'bad' : 'good'} role="status">
            {status.note}
          </p>
        )}
      </section>
      <section className="card settings">
        <h2>
          <span className="icon">
            <SlidersHorizontal />
          </span>
          Contexto do Storage
        </h2>
        {json ? (
          <p>Os campos de contexto serão lidos diretamente do JSON.</p>
        ) : (
          <>
            <Field
              label="Visão"
              inputMode="numeric"
              placeholder="Código"
              value={context.viewCode}
              onChange={(e) =>
                update('viewCode', e.target.value.replace(/\D/g, ''))
              }
            />
            <Field
              label="Atributo"
              placeholder="Nome do atributo"
              value={context.attribute}
              onChange={(e) =>
                update('attribute', e.target.value.trim().toUpperCase())
              }
            />
            <button
              type="button"
              className="connect"
              onClick={lookup}
              disabled={!context.viewCode || !context.attribute || searching}
            >
              {searching ? <Loader2 className="spin" /> : <Search />}
              {searching ? 'Buscando…' : 'Buscar Storage'}
            </button>
            {lookupError && (
              <p role="alert" className="bad">
                {lookupError}
              </p>
            )}
            {destination && (
              <section className="lookup" role="status">
                <strong>
                  {destination.storageName || 'Sem Storage configurado'}
                </strong>
                <span>{destination.tableName}</span>
                <span>
                  Painel {destination.panelCode} · {destination.tasyUser}
                </span>
                <span>FK · {destination.fkAttribute}</span>
                {!persist && destination.additionalFields?.length > 0 && (
                  <span>
                    Campos adicionais ·{' '}
                    {destination.additionalFields
                      .map(
                        (field) =>
                          field.name +
                          (field.required === 'S'
                            ? ' (obrigatório)'
                            : ' (opcional)'),
                      )
                      .join(', ')}
                  </span>
                )}
                <small>
                  {destination.authenticated
                    ? 'Oracle · OPS_Projetos · sessão autenticada no Tasy'
                    : 'Oracle · OPS_Projetos · não foi possível validar a sessão do Tasy.'}
                </small>
                {destination.canPersist ? (
                  <label className="bind-option">
                    <input
                      type="checkbox"
                      checked={persist}
                      onChange={(e) => togglePersist(e.target.checked)}
                    />
                    Vincular e salvar no Tasy
                  </label>
                ) : (
                  <small>
                    {!destination.authenticated
                      ? 'Valide a sessão do Tasy e busque o Storage novamente.'
                      : destination.storageName
                        ? 'Esta chave permite apenas consultar o destino.'
                        : 'A visão precisa de um Storage ativo para inclusão.'}
                  </small>
                )}
              </section>
            )}
            {persist && destination && (
              <>
                <Field
                  label={'FK · ' + destination.fkAttribute}
                  autoComplete="off"
                  placeholder="Valor do registro pai"
                  value={context.fk || ''}
                  onChange={(e) => update('fk', e.target.value)}
                />
                {destination.additionalFields.map((col) => (
                  <Field
                    key={col.name}
                    label={col.name}
                    optional={col.required !== 'S'}
                    autoComplete="off"
                    value={context.additionalFields?.[col.name] || ''}
                    onChange={(e) =>
                      update('additionalFields', {
                        ...context.additionalFields,
                        [col.name]: e.target.value,
                      })
                    }
                  />
                ))}
              </>
            )}
            {!persist && !destination && (
              <details className="manual-panel">
                <summary>Painel do Tasy (avançado)</summary>
                <p>
                  Código interno da tela. A busca identifica o painel pela visão
                  e pelo atributo.
                </p>
                <Field
                  label="Painel"
                  optional
                  inputMode="numeric"
                  placeholder="Para envio avulso"
                  value={context.panelCode}
                  onChange={(e) =>
                    update('panelCode', e.target.value.replace(/\D/g, ''))
                  }
                />
              </details>
            )}
          </>
        )}
      </section>
    </aside>
  )
}

export function FilePicker({ value, select }) {
  const [over, setOver] = useState(false)
  const [size, setSize] = useState(0)
  function choose(file) {
    if (file) {
      setSize(file.size)
      select(file)
    }
  }
  return (
    <label
      className={'drop ' + (over ? 'over' : '')}
      onDragOver={(e) => {
        e.preventDefault()
        setOver(true)
      }}
      onDragLeave={() => setOver(false)}
      onDrop={(e) => {
        e.preventDefault()
        setOver(false)
        choose(e.dataTransfer.files[0])
      }}
    >
      <input
        type="file"
        aria-label="Selecionar arquivo"
        accept=".pdf,.png,.jpg,.jpeg,.gif,.webp,.txt"
        onChange={(e) => {
          choose(e.target.files[0])
          e.target.value = ''
        }}
      />
      {value.fileName ? (
        <>
          <FileCheck2 />
          <strong>{value.fileName}</strong>
          <p>
            {value.contentType} ·{' '}
            {sizeLabel(
              size ||
                Math.floor((value.base64.replace(/=+$/, '').length * 3) / 4),
            )}
          </p>
          <span>Trocar arquivo</span>
        </>
      ) : (
        <>
          <CloudUpload />
          <strong>
            Arraste um arquivo ou <span>selecione no computador</span>
          </strong>
          <p>PDF, PNG, JPEG, GIF, WebP ou TXT</p>
        </>
      )}
    </label>
  )
}
