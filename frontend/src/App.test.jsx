import {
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
  fill(/Painel/, '5')
  fill('Visão', '17')
  fill('Atributo', 'FILE')
  fill('Nome do arquivo', data.fileName)
  fill('Tipo MIME', data.contentType)
  fill('Conteúdo Base64', data.base64)
}
afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

it('inicia no Base64, valida prefixo, quebras e mostra o tamanho', async () => {
  setup()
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
  setup()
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
  render(<App />)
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
  render(<App />)
  fill('API Key', 'simulated')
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
  setup()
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
