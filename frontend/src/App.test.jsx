import {
  act,
  render,
  fireEvent,
  screen,
  waitFor,
  cleanup,
} from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import App from './App'
import { inspect, parseJson, readFile, defaultLimit } from './payload'

const data = {
  panelCode: 5,
  viewCode: 17,
  attribute: 'FILE',
  fileName: 'olá.txt',
  contentType: 'text/plain',
  base64: 'SGVsbG8=',
}
const fill = (label, value) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } })
const click = (text) => fireEvent.click(screen.getByText(text))
function setup() {
  render(<App />)
  fill('API Key', 'simulated')

  fill('Visão', '17')
  fill('Atributo', 'FILE')
}

const available = {
  success: true,
  storageValid: true,
  storageName: 'DEMO',
  panelCode: 5,
  canUpload: true,
  authenticated: true,
  canPersist: false,
  additionalFields: [],
}
const responseFor = (body) => ({
  ok: true,
  status: 200,
  json: async () => body,
})
async function unlock() {
  const next = globalThis.fetch
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(responseFor(available)))
  setup()
  click('Buscar Storage')
  await screen.findByText('DEMO')
  vi.stubGlobal('fetch', next)
}
async function withFile() {
  await unlock()
  fill('Nome do arquivo', data.fileName)
  fill('Tipo MIME', data.contentType)
  fill('Conteúdo Base64', data.base64)
}
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
})

it('preenche a chave local em desenvolvimento e limpa ao mudar a URL', async () => {
  vi.stubEnv('MODE', 'development')
  const key = 'x'.repeat(43)
  const request = vi
    .fn()
    .mockResolvedValueOnce({ status: 200, json: async () => ({ key }) })
    .mockResolvedValueOnce({
      status: 200,
      ok: true,
      json: async () => ({ backend: 'UP', tasyReachable: true }),
    })
  vi.stubGlobal('fetch', request)
  render(<App />)
  const input = screen.getByLabelText('API Key')
  await waitFor(() => expect(input.value).toBe(key))
  expect(input.type).toBe('password')
  expect(request).toHaveBeenCalledTimes(1)
  expect(request).toHaveBeenCalledWith(
    '/__dev/test-key',
    expect.objectContaining({
      method: 'POST',
      mode: 'same-origin',
      cache: 'no-store',
      redirect: 'error',
    }),
  )
  click('Testar conexão')
  await screen.findByText('API e Tasy acessíveis.')
  expect(request.mock.calls[1][1].headers['X-API-Key']).toBe(key)
  fill('URL da API', 'https://example.org')
  expect(input.value).toBe('')
  expect(request).toHaveBeenCalledTimes(2)
  expect(localStorage.length).toBe(0)
  expect(sessionStorage.length).toBe(0)
})

it.each([
  ['production', 'http://127.0.0.1:8082'],
  ['development', 'https://example.org'],
  ['development', 'http://localhost.example.org:8082'],
])('não solicita a chave em %s com destino %s', (mode, url) => {
  vi.stubEnv('MODE', mode)
  vi.stubEnv('VITE_API_URL', url)
  vi.stubGlobal('fetch', vi.fn())
  render(<App />)
  expect(screen.getByLabelText('API Key').value).toBe('')
  expect(fetch).not.toHaveBeenCalled()
})

it.each(['API Key', 'URL da API'])(
  'respeita a edição de %s durante o carregamento',
  async (label) => {
    vi.stubEnv('MODE', 'development')
    let resolve
    vi.stubGlobal(
      'fetch',
      vi.fn(
        () =>
          new Promise((done) => {
            resolve = done
          }),
      ),
    )
    render(<App />)
    const manual = label === 'API Key'
    fill(label, manual ? 'chave-manual' : 'https://example.org')
    await act(async () => {
      resolve({ status: 200, json: async () => ({ key: 'x'.repeat(43) }) })
    })
    expect(screen.getByLabelText('API Key').value).toBe(
      manual ? 'chave-manual' : '',
    )
  },
)

it('inicia no Base64, valida prefixo, quebras e mostra o tamanho', async () => {
  await withFile()
  expect(screen.getByRole('tab', { selected: true }).textContent).toBe('Base64')
  fill('Conteúdo Base64', 'data:text/plain;base64,SGVs\nbG8=')
  click('Validar')
  expect(await screen.findByText(/Conteúdo válido · 5 B/)).toBeTruthy()
  await waitFor(() => expect(screen.getByText('Limpar').disabled).toBe(false))
  click('Limpar')
  expect(screen.getByLabelText('Conteúdo Base64').value).toBe('')
})

it('recusa conteúdo inválido antes do envio', async () => {
  vi.stubGlobal('fetch', vi.fn())
  await withFile()
  fill('Conteúdo Base64', '!!!!')
  click('Enviar ao Storage')
  expect((await screen.findByRole('alert')).textContent).toContain('Base64')
  expect(fetch).not.toHaveBeenCalled()
})

it('lê o arquivo local e copia somente o Base64', async () => {
  const copy = vi.fn()
  Object.defineProperty(navigator, 'clipboard', {
    configurable: true,
    value: { writeText: copy },
  })
  const file = new File(['Hello'], data.fileName, { type: data.contentType })
  expect((await readFile(file, defaultLimit)).base64).toBe(data.base64)
  await unlock()
  click('Arquivo local')
  fireEvent.change(screen.getByLabelText('Selecionar arquivo'), {
    target: { files: [file] },
  })
  expect(await screen.findByText(data.fileName)).toBeTruthy()
  click('Copiar Base64')
  expect(copy).toHaveBeenCalledWith(data.base64)
})

it('valida estrutura JSON e rejeita conteúdo ativo', () => {
  expect(() => parseJson('{')).toThrow('JSON inválido')
  expect(() => parseJson('{}')).toThrow('Estrutura')
  expect(() => parseJson(JSON.stringify({ ...data, viewCode: '7' }))).toThrow(
    'visão',
  )
  expect(() =>
    inspect(
      { ...data, contentType: 'image/png', fileName: 'teste.png' },
      defaultLimit,
    ),
  ).toThrow('MIME')
  expect(() =>
    inspect(
      { ...data, contentType: 'text/html', fileName: 'teste.html' },
      defaultLimit,
    ),
  ).toThrow('MIME')
})

it('formata JSON, impede duplicação e exibe o retorno', async () => {
  let finish
  vi.stubGlobal(
    'fetch',
    vi.fn(
      () =>
        new Promise((resolve) => {
          finish = resolve
        }),
    ),
  )
  await unlock()
  click('JSON')
  fill('JSON da requisição', JSON.stringify(data))
  click('Formatar JSON')
  await waitFor(() =>
    expect(screen.getByLabelText('JSON da requisição').value).toBe(
      JSON.stringify(data, null, 2),
    ),
  )
  click('Enviar ao Storage')
  expect(screen.getByText('Enviando…').closest('fieldset').disabled).toBe(true)
  expect(fetch).toHaveBeenCalledTimes(1)
  const [url, request] = fetch.mock.calls[0]
  expect(url).toMatch(/\/api\/v1\/storage\/upload$/)
  expect(JSON.parse(request.body)).toEqual(data)
  expect(request.headers['X-API-Key']).toBe('simulated')
  const storagePath = 'tasy-storage://files/abc'
  finish({
    ok: true,
    status: 200,
    json: async () => ({
      success: true,
      requestId: 'req-22',
      storagePath,
      size: 5,
      processingTimeMs: 27,
    }),
  })
  expect(await screen.findByText('HTTP 200')).toBeTruthy()
  expect(screen.getByText(storagePath)).toBeTruthy()
  expect(screen.getByText('req-22')).toBeTruthy()
  expect(screen.getByText('27 ms')).toBeTruthy()
  expect(localStorage.length).toBe(0)
})

it('mostra erro HTTP do backend', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValue({
      ok: false,
      status: 403,
      json: async () => ({ success: false, message: 'Sem acesso' }),
    }),
  )
  await withFile()
  click('Enviar ao Storage')
  expect(await screen.findByText('HTTP 403')).toBeTruthy()
  expect(screen.getByRole('alert').textContent).toBe('Sem acesso')
})

it('testa conexão e limpa a chave ao mudar de URL', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      json: async () => ({ backend: 'UP', tasyReachable: true }),
    }),
  )
  setup()
  click('Testar conexão')
  expect(await screen.findByText('API e Tasy acessíveis.')).toBeTruthy()
  fill('URL da API', 'https://example.org')
  expect(screen.getByLabelText('API Key').value).toBe('')
})

it('testa a sessão apenas por ação explícita e sem incluir arquivo', async () => {
  vi.stubGlobal(
    'fetch',
    vi
      .fn()
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        json: async () => ({
          backend: 'UP',
          tasyReachable: true,
          sessionTestAvailable: true,
        }),
      })
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        json: async () => ({ success: true, authenticated: true }),
      }),
  )
  setup()
  click('Testar conexão')
  fireEvent.click(await screen.findByText('Testar sessão Tasy'))
  expect(
    await screen.findByText('Sessão técnica autenticada no Tasy.'),
  ).toBeTruthy()
  const [url, options] = fetch.mock.calls[1]
  expect(url).toMatch(/\/storage\/test-session$/)
  expect(options.method).toBe('POST')
  expect(options.body).toBeUndefined()
})

it('consulta visão e atributo sem mandar o arquivo e limpa o destino ao editar', async () => {
  const fetcher = vi.fn().mockResolvedValue({
    status: 200,
    ok: true,
    json: async () => ({
      success: true,
      panelCode: 12,
      viewCode: 17,
      attribute: 'FILE',
      tableName: 'DOCS',
      storageName: 'PERSON_FILES',
      storageValid: true,
      fkAttribute: 'CD_OWNER',
      tasyUser: 'integracoes',
      additionalFields: [{ name: 'NR_TYPE', type: 'NUMBER', required: 'S' }],
      authenticated: true,
      canPersist: true,
    }),
  })
  vi.stubGlobal('fetch', fetcher)
  render(<App />)
  fill('API Key', 'simulated')
  fill('Visão', '17')
  fill('Atributo', 'file')
  click('Buscar Storage')
  await screen.findByText('PERSON_FILES')
  expect(fetcher).toHaveBeenCalledTimes(1)
  const [url, options] = fetcher.mock.calls[0]
  expect(url).toMatch(/\/storage\/lookup$/)
  expect(JSON.parse(options.body)).toEqual({ viewCode: 17, attribute: 'FILE' })
  expect(
    screen.getByText(/Oracle · OPS_Projetos · sessão autenticada no Tasy/),
  ).toBeTruthy()
  expect(screen.getByText(/Painel 12 · integracoes/)).toBeTruthy()
  expect(screen.getByText(/NR_TYPE \(obrigatório\)/)).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Enviar ao Storage' }).disabled).toBe(true)
  click('Vincular e salvar no Tasy')
  expect(screen.getByRole('button', { name: 'Incluir anexo no Tasy' }).disabled).toBe(false)
  fill('FK · CD_OWNER', '0012')
  fill('NR_TYPE', '4')
  fill('Visão', '18')
  expect(screen.queryByRole('tablist')).toBeNull()
  expect(screen.queryByText('PERSON_FILES')).toBeNull()
  expect(screen.queryByLabelText('FK · CD_OWNER')).toBeNull()
})

it('usa a chave autenticada para enviar quando o Storage foi resolvido', async () => {
  const fetcher = vi.fn().mockResolvedValue({
    status: 200,
    ok: true,
    json: async () => ({
      success: true,
      authenticated: true,
      canUpload: true,
      canPersist: false,
      storageName: 'DOCS',
      storageValid: true,
      additionalFields: [],
    }),
  })
  vi.stubGlobal('fetch', fetcher)
  setup()
  click('Buscar Storage')
  await screen.findByText('DOCS')
  expect(screen.queryByText('Esta chave permite apenas consultar o destino.')).toBeNull()
  expect(screen.getByRole('button', { name: 'Enviar ao Storage' }).disabled).toBe(false)
  expect(fetcher).toHaveBeenCalledTimes(1)
  expect(fetcher.mock.calls[0][0]).toMatch(/\/storage\/lookup$/)
})

it('mantém todas as origens bloqueadas até achar Storage válido e apaga o arquivo ao trocar de contexto', async () => {
  const request = vi
    .fn()
    .mockResolvedValueOnce(
      responseFor({ ...available, storageValid: false, storageName: null }),
    )
    .mockResolvedValueOnce(
      responseFor({
        ...available,
        panelCode: 1012987,
        panelCodes: [1012987, 1021015],
        canUpload: true,
      }),
    )
    .mockRejectedValueOnce(new Error('offline'))
  vi.stubGlobal('fetch', request)
  setup()
  expect(screen.queryByRole('tablist')).toBeNull()
  click('Buscar Storage')
  await screen.findByText('Sem Storage válido')
  expect(screen.queryByLabelText('Selecionar arquivo')).toBeNull()
  expect(screen.queryByRole('tablist')).toBeNull()
  click('Buscar Storage')
  await screen.findByText('DEMO')
  expect(screen.queryByLabelText('Painel Tasy')).toBeNull()
  fill('Conteúdo Base64', data.base64)
  click('Buscar Storage')
  await screen.findByText('Falha de conexão ao consultar o Storage.')
  expect(screen.queryByRole('tablist')).toBeNull()
  expect(screen.queryByLabelText('Conteúdo Base64')).toBeNull()
  expect(request).toHaveBeenCalledTimes(3)
})

it.each(['Visão', 'Atributo', 'API Key', 'URL da API'])(
  'bloqueia arquivos novamente ao editar %s',
  async (field) => {
    await unlock()
    click('Arquivo local')
    expect(screen.getByLabelText('Selecionar arquivo')).toBeTruthy()
    fill(field, field === 'Visão' ? '123' : 'alterado')
    expect(screen.queryByRole('tablist')).toBeNull()
  },
)

it('recusa um JSON com destino diferente da consulta', async () => {
  const fetcher = vi.fn()
  vi.stubGlobal('fetch', fetcher)
  await unlock()
  click('JSON')
  fill('JSON da requisição', JSON.stringify({ ...data, viewCode: 99 }))
  click('Enviar ao Storage')
  expect((await screen.findByRole('alert')).textContent).toContain(
    'Storage consultado',
  )
  expect(fetcher).not.toHaveBeenCalled()
})
