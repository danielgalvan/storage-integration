// @vitest-environment node
import { afterEach, expect, it, vi } from 'vitest'
import { readFile } from 'node:fs/promises'
import { localTestKey } from './localTestKey'

vi.mock('node:fs/promises', () => ({ readFile: vi.fn() }))
afterEach(() => vi.resetAllMocks())

function handler(host = '127.0.0.1') {
  const use = vi.fn()
  localTestKey().configureServer({
    config: { server: { host } },
    middlewares: { use },
  })
  return use.mock.calls[0]?.[0]
}

async function simulate(changes = {}) {
  const req = {
    url: '/__dev/test-key',
    method: 'POST',
    headers: {
      host: '127.0.0.1:5175',
      origin: 'http://127.0.0.1:5175',
      'sec-fetch-site': 'same-origin',
    },
    socket: { remoteAddress: '127.0.0.1', localPort: 5175 },
    ...changes,
  }
  const res = {
    setHeader: vi.fn(),
    writeHead: vi.fn().mockReturnThis(),
    end: vi.fn(),
  }
  await handler()(req, res, vi.fn())
  return res
}

it('só instala o middleware no Vite local em desenvolvimento', () => {
  const { apply } = localTestKey()
  expect(apply({}, { command: 'serve', mode: 'development' })).toBe(true)
  expect(apply({}, { command: 'build', mode: 'development' })).toBe(false)
  expect(apply({}, { command: 'serve', mode: 'production' })).toBe(false)
  expect(
    apply({}, { command: 'serve', mode: 'development', isPreview: true }),
  ).toBe(false)
  expect(handler('0.0.0.0')).toBeUndefined()
  expect(handler(true)).toBeUndefined()
})

it('lê a chave sem cache apenas para a mesma origem local', async () => {
  const key = 't'.repeat(43)
  readFile.mockResolvedValueOnce(key + '\r\n')
  const response = await simulate()
  expect(response.setHeader).toHaveBeenCalledWith('Cache-Control', 'no-store')
  expect(response.end).toHaveBeenCalledWith(JSON.stringify({ key }))
})

it('mantém o preenchimento manual se o arquivo não existir ou for inválido', async () => {
  readFile.mockRejectedValueOnce(Error()).mockResolvedValueOnce('invalida')
  for (let i = 0; i < 2; i++) {
    const response = await simulate()
    expect(response.writeHead).toHaveBeenCalledWith(204)
    expect(response.end).toHaveBeenCalledWith()
  }
})

it('recusa outras origens, máquinas, portas e requisições GET antes de ler a chave', async () => {
  for (const changes of [
    { method: 'GET' },
    { socket: { remoteAddress: '192.0.2.10', localPort: 5175 } },
    { socket: { remoteAddress: '127.0.0.1', localPort: 5176 } },
    {
      headers: {
        host: '127.0.0.1:5175',
        origin: 'http://localhost:5175',
        'sec-fetch-site': 'same-origin',
      },
    },
    {
      headers: {
        host: 'example.org:5175',
        origin: 'http://example.org:5175',
        'sec-fetch-site': 'same-origin',
      },
    },
    {
      headers: {
        host: '127.0.0.1:5175',
        origin: 'http://127.0.0.1:5175',
        'sec-fetch-site': 'cross-site',
      },
    },
  ]) {
    const response = await simulate(changes)
    expect(response.writeHead).toHaveBeenCalledWith(403)
  }
  expect(readFile).not.toHaveBeenCalled()
})
