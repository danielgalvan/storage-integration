export const formats = {
  pdf: 'application/pdf',
  png: 'image/png',
  jpg: 'image/jpeg',
  jpeg: 'image/jpeg',
  gif: 'image/gif',
  webp: 'image/webp',
  txt: 'text/plain',
}
export const defaultLimit = 20 * 1024 * 1024
export const emptyFile = { fileName: '', contentType: '', base64: '' }
export function attachmentFields(context, destination) {
  const fk = context.fk?.trim()
  if (!fk) throw Error('Informe a FK do registro pai.')
  const fields = {}
  for (const col of destination.additionalFields) {
    const value = context.additionalFields?.[col.name]?.trim()
    if (value) fields[col.name] = value
    else if (col.required === 'S')
      throw Error('Informe o campo ' + col.name + '.')
  }
  return {
    fk,
    ...(Object.keys(fields).length ? { additionalFields: fields } : {}),
  }
}

export const emptyContext = { panelCode: '', viewCode: '', attribute: '' }

export function sizeLabel(bytes) {
  if (bytes < 1024) return bytes + ' B'
  const large = bytes >= 1024 * 1024
  return (
    (bytes / (large ? 1048576 : 1024)).toLocaleString('pt-BR', {
      maximumFractionDigits: 2,
    }) + (large ? ' MB' : ' KB')
  )
}

export function makePayload(file, context) {
  return {
    ...(context.panelCode ? { panelCode: Number(context.panelCode) } : {}),
    viewCode: Number(context.viewCode),
    attribute: context.attribute,
    ...file,
  }
}

export function parseJson(raw) {
  let data
  try {
    data = JSON.parse(raw)
  } catch {
    throw Error('JSON inválido. Confira as aspas, vírgulas e chaves.')
  }
  if (
    !data ||
    typeof data !== 'object' ||
    Array.isArray(data) ||
    Object.keys(data).some(
      (k) =>
        !Object.hasOwn(
          { ...emptyContext, ...emptyFile, fk: null, additionalFields: null },
          k,
        ),
    ) ||
    ['fileName', 'contentType', 'base64', 'attribute'].some(
      (k) => typeof data[k] !== 'string',
    )
  ) {
    throw Error('Estrutura inválida. Confira os campos da requisição.')
  }
  checkContext(data)
  if (Object.hasOwn(data, 'fk') || Object.hasOwn(data, 'additionalFields')) {
    if (
      data.panelCode != null ||
      !['number', 'string'].includes(typeof data.fk) ||
      !String(data.fk).trim() ||
      (data.additionalFields !== undefined &&
        (!data.additionalFields ||
          typeof data.additionalFields !== 'object' ||
          Array.isArray(data.additionalFields)))
    ) {
      throw Error(
        'Informe a FK e os campos adicionais do anexo. O painel será resolvido pela visão.',
      )
    }
  }
  return data
}

export function checkContext(data) {
  const valid = (n) => Number.isInteger(n) && n > 0 && n <= 2147483647
  if (
    !valid(data.viewCode) ||
    (data.panelCode != null && !valid(data.panelCode)) ||
    !/^[a-zA-Z][a-zA-Z0-9_]{0,127}$/.test(data.attribute)
  ) {
    throw Error('Confira a visão, o atributo e o painel do Storage.')
  }
}

function hasSignature(type, binary) {
  switch (type) {
    case 'application/pdf':
      return binary.startsWith('%PDF-')
    case 'image/png':
      return binary.startsWith('\x89PNG\r\n\x1a\n')
    case 'image/jpeg':
      return binary.startsWith('\xff\xd8\xff')
    case 'image/gif':
      return /^GIF8[79]a/.test(binary)
    case 'image/webp':
      return binary.startsWith('RIFF') && binary.slice(8, 12) === 'WEBP'
    case 'text/plain':
      return !/[\0-\x08\x0B\x0C\x0E-\x1F]/.test(binary)
    default:
      return false
  }
}

export function inspect(data, max, preview = false) {
  const { fileName, contentType, base64 } = data
  const type = contentType.toLowerCase()
  if (
    !/^[\p{L}\p{N}_-][\p{L}\p{N} ._()\-]{0,245}\.[a-zA-Z0-9]{1,5}$/u.test(
      fileName,
    ) ||
    fileName.includes('..') ||
    new TextEncoder().encode(fileName).length > 255 ||
    /^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])\./i.test(fileName)
  )
    throw Error('Informe um nome de arquivo válido, sem caminhos.')
  if (formats[fileName.split('.').at(-1).toLowerCase()] !== type)
    throw Error('O tipo MIME não corresponde à extensão ou não é permitido.')
  let encoded = base64.replace(/[\r\n]/g, '')
  if (/^data:/i.test(encoded)) {
    const prefix = 'data:' + type + ';base64,'
    if (encoded.slice(0, prefix.length).toLowerCase() !== prefix)
      throw Error('O prefixo Data URI não corresponde ao tipo MIME.')
    encoded = encoded.slice(prefix.length)
  }
  if (!encoded) throw Error('Informe o conteúdo Base64.')
  if (encoded.length > 4 * Math.ceil(max / 3))
    throw Error('O arquivo excede ' + sizeLabel(max) + '.')
  let binary
  try {
    if (encoded.length % 4 || /\s/.test(encoded)) throw Error()
    binary = atob(encoded)
  } catch {
    throw Error('O conteúdo Base64 é inválido.')
  }
  if (binary.length > max)
    throw Error('O arquivo excede ' + sizeLabel(max) + '.')
  if (!hasSignature(type, binary))
    throw Error('O conteúdo não corresponde ao tipo MIME.')
  let bytes
  if (type === 'text/plain' || preview) {
    bytes = new Uint8Array(binary.length)
    for (let i = 0; i < bytes.length; i++) bytes[i] = binary.charCodeAt(i)
    if (type === 'text/plain') {
      try {
        new TextDecoder('utf-8', { fatal: true }).decode(bytes)
      } catch {
        throw Error('O arquivo de texto deve usar UTF-8.')
      }
    }
  }
  return { size: binary.length, type, bytes: preview ? bytes : undefined }
}

export function readFile(file, max) {
  return new Promise((resolve, reject) => {
    if (file.size > max)
      return reject(Error('O arquivo excede ' + sizeLabel(max) + '.'))
    if (!file.size) return reject(Error('O arquivo está vazio.'))
    const reader = new FileReader()
    reader.onload = () =>
      resolve({
        fileName: file.name,
        contentType:
          file.type || formats[file.name.split('.').at(-1).toLowerCase()] || '',
        base64: reader.result.split(',')[1],
      })
    reader.onerror = () => reject(Error('Não foi possível ler o arquivo.'))
    reader.readAsDataURL(file)
  })
}
