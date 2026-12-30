export const formats = {
  pdf: 'application/pdf',
  xls: 'application/vnd.ms-excel',
  xlsx: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  png: 'image/png',
  jpg: 'image/jpeg',
  jpeg: 'image/jpeg',
  gif: 'image/gif',
  webp: 'image/webp',
  txt: 'text/plain',
}
export const defaultLimit = 20 * 1024 * 1024
export const emptyFile = { fileName: '', contentType: '', base64: '' }

export function selectedFkAttribute(context, destination) {
  const explicit = context.fkAttribute?.trim()
  if (explicit) return explicit
  if (destination.fkAttribute) return destination.fkAttribute
  const filled = (destination.fkCandidates || []).filter((column) =>
    String(context.additionalFields?.[column.name] ?? '').trim(),
  )
  if (filled.length === 1) return filled[0].name
  const requiredText = filled.filter(
    (column) => column.required === 'S' && column.type !== 'NUMBER',
  )
  return requiredText.length === 1 ? requiredText[0].name : ''
}

function columnError(value, column) {
  const text = value == null ? '' : String(value)
  if (!text.trim())
    return column.required === 'S' ? `Informe ${column.name}.` : ''
  if (column.type === 'NUMBER') {
    if (!/^[0-9]{1,18}$/.test(text) || /^0+$/.test(text))
      return `${column.name} deve ser um número inteiro positivo com até 18 dígitos.`
    return ''
  }
  if (text !== text.trim())
    return `${column.name} não pode começar ou terminar com espaço.`
  if ([...text].length > column.length)
    return `${column.name} aceita até ${column.length} caracteres.`
  if (/[\u0000-\u001F\u007F]/.test(text))
    return `${column.name} contém caracteres inválidos.`
  return ''
}

export function attachmentValidation(context, destination) {
  const errors = {}
  const fkAttribute = selectedFkAttribute(context, destination)
  if (destination.fkCandidates?.length > 1 && !fkAttribute) {
    errors.fkAttribute = 'Selecione a coluna FK.'
  }
  const fkColumn = destination.fkCandidates?.find(
    (column) => column.name === fkAttribute,
  )
  const fkValue = String(
    context.fk || context.additionalFields?.[fkAttribute] || '',
  )
  if (!fkValue.trim()) {
    errors.fk = 'Informe o valor da FK.'
  } else if (fkColumn) {
    const error = columnError(fkValue, { ...fkColumn, required: 'S' })
    if (error) errors.fk = error
  }

  for (const column of destination.additionalFields || []) {
    if (column.name === fkAttribute) continue
    const error = columnError(context.additionalFields?.[column.name], column)
    if (error) errors['additionalFields.' + column.name] = error
  }
  return errors
}

export function attachmentFields(context, destination) {
  const errors = attachmentValidation(context, destination)
  if (Object.keys(errors).length) throw Error(Object.values(errors)[0])
  const fkAttribute = selectedFkAttribute(context, destination)
  if (!fkAttribute) throw Error('Selecione a coluna FK do registro pai.')
  const fk = String(
    context.fk || context.additionalFields?.[fkAttribute] || '',
  ).trim()
  const fields = {}
  const panels = destination.panelCodes || []
  const panelCode = context.panelCode?.trim()
    ? Number(context.panelCode)
    : panels.length === 1
      ? panels[0]
      : panels.length === 0
        ? destination.panelCode
        : null
  for (const col of (destination.additionalFields || []).filter(
    (item) => item.name !== fkAttribute,
  )) {
    const value = context.additionalFields?.[col.name]
    if (value != null && String(value).trim()) fields[col.name] = String(value)
  }
  return {
    ...(panelCode ? { panelCode } : {}),
    fkAttribute,
    fk,
    ...(Object.keys(fields).length ? { additionalFields: fields } : {}),
  }
}

export const emptyContext = {
  panelCode: '',
  viewCode: '',
  attribute: '',
  fkAttribute: '',
  activeFeatureCode: '',
}

export function sizeLabel(bytes) {
  if (bytes < 1024) return bytes + ' B'
  const large = bytes >= 1024 * 1024
  return (
    (bytes / (large ? 1048576 : 1024)).toLocaleString('pt-BR', {
      maximumFractionDigits: 2,
    }) + (large ? ' MB' : ' KB')
  )
}

export function completedFileName(file) {
  const name = file.fileName.trim()
  if (!name || /\.[a-zA-Z0-9]{1,5}$/.test(name)) return name
  const type = detectType(file.base64)
  const extension = Object.keys(formats).find(ext => formats[ext] === type)
  return extension ? name + '.' + extension : name
}

export function makePayload(file, context) {
  return {
    ...(context.panelCode ? { panelCode: Number(context.panelCode) } : {}),
    viewCode: Number(context.viewCode),
    attribute: context.attribute,
    ...file,
    fileName: completedFileName(file),
    contentType: detectType(file.base64),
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
          {
            ...emptyContext,
            ...emptyFile,
            fk: null,
            additionalFields: null,
          },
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
      !['number', 'string'].includes(typeof data.fk) ||
      !String(data.fk).trim() ||
      (data.fkAttribute != null &&
        (typeof data.fkAttribute !== 'string' ||
          !/^[a-zA-Z][a-zA-Z0-9_]{0,127}$/.test(data.fkAttribute))) ||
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
    (data.activeFeatureCode != null && !valid(data.activeFeatureCode)) ||
    !/^[a-zA-Z][a-zA-Z0-9_]{0,127}$/.test(data.attribute)
  ) {
    throw Error('Confira a visão, o atributo e o painel do Storage.')
  }
}

export function detectType(base64) {
  if (!base64?.trim()) return ''
  try {
    const binary = atob(base64.replace(/^data:[^,]*;base64,/i, '').replace(/[\r\n]/g, ''))
    return [...new Set(Object.values(formats))].filter(type => type !== 'text/plain')
      .concat('text/plain').find(type => hasSignature(type, binary)) || ''
  } catch { return '' }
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
    case 'application/vnd.ms-excel':
      return binary.startsWith('\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1') &&
        (binary.includes('W\0o\0r\0k\0b\0o\0o\0k\0') || binary.includes('B\0o\0o\0k\0'))
    case 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet':
      return binary.startsWith('PK\x03\x04') && binary.includes('xl/workbook.xml') && binary.includes('[Content_Types].xml')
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
          detectType(reader.result.split(',')[1]),
        base64: reader.result.split(',')[1],
      })
    reader.onerror = () => reject(Error('Não foi possível ler o arquivo.'))
    reader.readAsDataURL(file)
  })
}
