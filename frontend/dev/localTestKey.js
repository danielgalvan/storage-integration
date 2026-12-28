import { readFile } from 'node:fs/promises'
import { homedir } from 'node:os'
import { join } from 'node:path'

const keyFile = join(homedir(), '.tasy-storage', 'dev', 'api-key.txt')
const loopback = ['127.0.0.1', '::1', '::ffff:127.0.0.1']

function sameLocalOrigin(req) {
  const { host, origin } = req.headers
  const { remoteAddress, localPort, encrypted } = req.socket
  return (
    req.method === 'POST' &&
    loopback.includes(remoteAddress) &&
    ['localhost', '127.0.0.1', '[::1]'].some(
      (name) => host === name + ':' + localPort,
    ) &&
    origin === (encrypted ? 'https://' : 'http://') + host &&
    req.headers['sec-fetch-site'] === 'same-origin'
  )
}

export function localTestKey() {
  return {
    name: 'storage-local-test-key',
    apply: (_, env) =>
      env.command === 'serve' && env.mode === 'development' && !env.isPreview,
    configureServer(server) {
      const host = server.config.server.host ?? 'localhost'
      if (!['localhost', '127.0.0.1', '::1'].includes(host)) return

      server.middlewares.use(async (req, res, next) => {
        if (req.url !== '/__dev/test-key') return next()
        res.setHeader('Cache-Control', 'no-store')
        res.setHeader('Cross-Origin-Resource-Policy', 'same-origin')
        if (!sameLocalOrigin(req)) return res.writeHead(403).end()
        try {
          const key = (await readFile(keyFile, 'utf8')).trim()
          if (/^[A-Za-z0-9_-]{43}$/.test(key)) {
            res.setHeader('Content-Type', 'application/json')
            return res.end(JSON.stringify({ key }))
          }
        } catch {
          // Sem arquivo de testes, a chave continua disponível para digitação manual.
        }
        res.writeHead(204).end()
      })
    },
  }
}
