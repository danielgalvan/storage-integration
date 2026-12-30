import { Clipboard, Copy, Terminal, Timer } from 'lucide-react'
import { sizeLabel } from './payload'

export default function Result({ result, copy, loading }) {
  const data = result?.data
  const tasyValidation = data?.errorCode === 'TASY_VALIDATION_FAILED'
  return (
    <section className="card result" aria-live="polite">
      <div className="row">
        <h2>
          <Terminal />
          {tasyValidation ? 'Validação do Tasy' : 'Resposta da API'}
        </h2>
        {result && (
          <button
            className="text"
            onClick={() => copy(JSON.stringify(data, null, 2))}
          >
            <Clipboard />
            Copiar resposta
          </button>
        )}
      </div>
      {!result ? (
        <p className="waiting">
          {loading
            ? 'Aguardando resposta…'
            : 'Envie um arquivo para ver a resposta aqui.'}
        </p>
      ) : (
        <>
          <div className="metrics">
            <span className={result.ok ? 'good' : 'bad'}>
              HTTP {result.status}
            </span>
            <span>
              <Timer />
              {data.processingTimeMs ?? result.elapsed} ms
            </span>
            {data.size != null && <span>{sizeLabel(data.size)}</span>}
            {data.panelCode != null && <span>Painel {data.panelCode}</span>}
            <span>{data.fileName}</span>
          </div>
          {data.requestId && (
            <p>
              Request ID <code>{data.requestId}</code>
            </p>
          )}
          {data.storagePath && (
            <div className="path">
              <code>{data.storagePath}</code>
              <button onClick={() => copy(data.storagePath)}>
                <Copy />
                Copiar caminho
              </button>
            </div>
          )}
          {data.message && (
            <p role="alert" className="bad">
              {data.message}
            </p>
          )}
          <pre>{JSON.stringify(data, null, 2)}</pre>
        </>
      )}
    </section>
  )
}
