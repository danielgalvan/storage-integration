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

function fieldLabel(column) {
  const name = column?.label || column?.name || ''
  const words = name.replace(/^(NR_SEQ_|CD_|NR_|IE_|DS_)/, '').toLowerCase().replaceAll('_', ' ')
  return words ? words[0].toUpperCase() + words.slice(1) : 'Registro'
}

export function Field({ label, optional, required, error, hint, confirmed, children, ...props }) {
  return (
    <label className={error ? 'field invalid' : 'field'}>
      <span>
        {label}
        {required && <small>Obrigatório</small>}
        {optional && <small>Opcional</small>}
      </span>
      {children || <input aria-invalid={Boolean(error)} {...props} />}
      {hint && <small className="field-technical">{hint}</small>}
      {confirmed && !error && <small className="field-confirmed">✓ Referência encontrada</small>}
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
            <span className={destination.authenticated ? 'good' : 'bad'}>
              {destination.authenticated ? '● Conectado como ' : 'Sessão indisponível · '}
              {destination.tasyUser}
            </span>
            <details className="destination-details">
              <summary>Detalhes técnicos</summary>
              <dl>
                <dt>Tabela</dt><dd>{destination.tableName}</dd>
                <dt>Ambiente</dt><dd>OPS_Projetos · Oracle</dd>
                <dt>Visão</dt><dd>{context.viewCode}</dd>
                <dt>Atributo</dt><dd>{context.attribute}</dd>
              </dl>
            </details>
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
        {persist && destination && (
          <>
            <h2 className="binding-title">Vincular documento</h2>
            {destination.fkCandidates?.length > 1 && (
              <Field label="Vincular a" error={fieldErrors.fkAttribute}>
                <div className="select-wrap">
                  <select
                    aria-label="Vincular a"
                    aria-invalid={Boolean(fieldErrors.fkAttribute)}
                    value={fkAttribute}
                    onChange={(e) => update('fkAttribute', e.target.value)}
                  >
                    <option value="">Selecione o vínculo</option>
                    {destination.fkCandidates.map((column) => (
                      <option key={column.name} value={column.name}>
                        {fieldLabel(column)}
                      </option>
                    ))}
                  </select>
                  <ChevronDown aria-hidden="true" />
                </div>
              </Field>
            )}
            <Field
              label={fieldLabel(fkColumn)}
              hint={fkAttribute}
              confirmed={Boolean(fieldCheck && !fieldCheckError && !fieldErrors.fk)}
              autoComplete="off"
              placeholder={fkAttribute ? 'Informe o código' : 'Selecione o vínculo'}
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
                  label={fieldLabel(col)}
                  hint={col.name}
                  confirmed={Boolean(fieldCheck && !fieldCheckError && col.fk === 'S' && context.additionalFields?.[col.name])}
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
              Verificar dados
            </button>
            <small className="test-fields-hint">
              Confere o preenchimento e a existência das referências no Oracle.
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
