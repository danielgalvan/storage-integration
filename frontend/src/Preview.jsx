import { useEffect, useRef, useState } from 'react'
import { X } from 'lucide-react'

function Pdf({ bytes }) {
  const canvas = useRef(null)
  const [error, setError] = useState('')
  const [pages, setPages] = useState(0)
  useEffect(() => {
    let task,
      render,
      cancelled = false
    async function show() {
      const [pdf, worker] = await Promise.all([
        import('pdfjs-dist'),
        import('pdfjs-dist/build/pdf.worker.min.mjs?url'),
      ])
      if (cancelled) return
      pdf.GlobalWorkerOptions.workerSrc = worker.default
      task = pdf.getDocument({
        data: bytes.slice(),
        isEvalSupported: false,
        enableXfa: false,
        maxImageSize: 16000000,
        disableFontFace: true,
        useWorkerFetch: false,
      })
      const doc = await task.promise
      const page = await doc.getPage(1)
      if (cancelled) return
      const initial = page.getViewport({ scale: 1 })
      const viewport = page.getViewport({
        scale: Math.min(1400 / initial.width, 1800 / initial.height, 2),
      })
      const target = canvas.current
      target.width = viewport.width
      target.height = viewport.height
      render = page.render({
        canvas: target,
        viewport,
        annotationMode: pdf.AnnotationMode.DISABLE,
      })
      await render.promise
      if (!cancelled) setPages(doc.numPages)
    }
    show().catch(() => {
      if (!cancelled) setError('Não foi possível abrir a prévia do PDF.')
    })
    return () => {
      cancelled = true
      render?.cancel()
      task?.destroy()
    }
  }, [bytes])
  return (
    <>
      {error || (pages ? 'Página 1 de ' + pages : 'Carregando PDF…')}
      <canvas ref={canvas} />
    </>
  )
}

export default function Preview({ value, onClose }) {
  const dialog = useRef(null)
  const [url, setUrl] = useState('')
  useEffect(() => {
    dialog.current.showModal()
    if (value.type === 'application/pdf') return
    const url = URL.createObjectURL(
      new Blob([value.bytes], { type: value.type }),
    )
    setUrl(url)
    return () => URL.revokeObjectURL(url)
  }, [value])
  return (
    <dialog ref={dialog} onClose={onClose}>
      <div className="row">
        <strong>Pré-visualização</strong>
        <button aria-label="Fechar" onClick={onClose}>
          <X />
        </button>
      </div>
      {value.type === 'application/pdf' ? (
        <Pdf bytes={value.bytes} />
      ) : (
        url && <img src={url} alt="Prévia do arquivo" />
      )}
    </dialog>
  )
}
