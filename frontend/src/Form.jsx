import {
  CloudUpload,
  Eye,
  EyeOff,
  FileCheck2,
  ChevronDown,
  Loader2,
  Plug,
  SlidersHorizontal,
  Search,
  Wifi,
} from 'lucide-react'
import { useState } from 'react'
import { selectedFkAttribute, sizeLabel } from './payload'

export function Field({ label, optional, required, error, children, ...props }) {
  return (
    <label className={error ? 'field invalid' : 'field'}>
      <span>
        {label}
        {required && <small>Obrigatório</small>}
        {optional && <small>Opcional</small>}
      </span>
      {children || <input aria-invalid={Boolean(error)} {...props} />}
      {error && (
        <small className="field-error" role="alert">
          {error}
        </small>
      )}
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
  fieldErrors,
  fieldCheck,
  fieldCheckError,
  testFields,
}) {
  const [visible, toggle] = useState(false)
  const fkAttribute = destination
    ? selectedFkAttribute(context, destination)
    : ''
  const fkColumn = destination?.fkCandidates?.find(
    (column) => column.name === fkAttribute,
  )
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
              {destination.storageValid
                ? destination.storageName
                : 'Sem Storage válido'}
            </strong>
            <span>{destination.tableName}</span>
            <span>{destination.tasyUser}</span>
            {destination.fkAttribute && (
              <span>FK · {destination.fkAttribute}</span>
            )}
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
            {destination.storageValid && destination.canPersist ? (
              <label className="bind-option">
                <input
                  type="checkbox"
                  checked={persist}
                  onChange={(e) => togglePersist(e.target.checked)}
                />
                Vincular e salvar no Tasy
              </label>
            ) : (
              destination.storageValid && !destination.authenticated && (
                <small>
                  Valide a sessão do Tasy e busque o Storage novamente.
                </small>
              )
            )}
          </section>
        )}
        {persist && destination && !json && (
          <>
            {destination.fkCandidates?.length > 1 && (
              <Field label="Coluna FK" error={fieldErrors.fkAttribute}>
                <div className="select-wrap">
                  <select
                    aria-label="Coluna FK"
                    aria-invalid={Boolean(fieldErrors.fkAttribute)}
                    value={fkAttribute}
                    onChange={(e) => update('fkAttribute', e.target.value)}
                  >
                    <option value="">Selecione a FK</option>
                    {destination.fkCandidates.map((column) => (
                      <option key={column.name} value={column.name}>
                        {column.name}
                      </option>
                    ))}
                  </select>
                  <ChevronDown aria-hidden="true" />
                </div>
              </Field>
            )}
            <Field
              label={
                'FK · ' +
                (fkAttribute || 'selecione a coluna')
              }
              autoComplete="off"
              placeholder={fkAttribute ? `Valor de ${fkAttribute}` : 'Selecione a coluna FK'}
              value={context.fk || context.additionalFields?.[fkAttribute] || ''}
              error={fieldErrors.fk}
              required
              inputMode={fkColumn?.type === 'NUMBER' ? 'numeric' : undefined}
              maxLength={fkColumn?.type === 'NUMBER' ? 18 : fkColumn?.length}
              onChange={(e) => update('fk', e.target.value)}
            />
            {destination.additionalFields
              .filter((col) => col.name !== fkAttribute)
              .map((col) => (
                <Field
                  key={col.name}
                  label={col.name}
                  optional={col.required !== 'S'}
                  required={col.required === 'S'}
                  error={fieldErrors['additionalFields.' + col.name]}
                  autoComplete="off"
                  inputMode={col.type === 'NUMBER' ? 'numeric' : undefined}
                  maxLength={col.type === 'NUMBER' ? 18 : col.length}
                  value={context.additionalFields?.[col.name] || ''}
                  onChange={(e) =>
                    update('additionalFields', {
                      ...context.additionalFields,
                      [col.name]: e.target.value,
                    })
                  }
                />
              ))}
            <button
              type="button"
              className="connect test-fields"
              onClick={testFields}
            >
              <FileCheck2 />
              Testar campos
            </button>
            <small className="test-fields-hint">
              Confere formato e obrigatoriedade sem gravar no Tasy.
            </small>
            {fieldCheck && (
              <p
                role="status"
                className={fieldCheckError ? 'bad' : 'good'}
              >
                {fieldCheck}
              </p>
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
        accept=".pdf,.png,.jpg,.jpeg,.gif,.webp,.txt,.xls,.xlsx"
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

