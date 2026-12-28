import { spawn, execFileSync } from 'node:child_process'
import { existsSync } from 'node:fs'
import { homedir } from 'node:os'
import { join, resolve } from 'node:path'
import { setTimeout as delay } from 'node:timers/promises'

const host = '127.0.0.1'
const port = Number(process.env.SERVER_PORT || 8082)
const uiPort = Number(process.env.FRONTEND_PORT || 5175)
const api = `http://${host}:${port}`
const ui = `http://${host}:${uiPort}/`
const cmd = process.env.ComSpec || 'cmd.exe'
const children = new Set()

async function ready(service) {
  const get = async (url) => {
    const response = await fetch(url, {
      redirect: 'error',
      signal: AbortSignal.timeout(4000),
    })
    if (!response.ok) throw Error('HTTP ' + response.status)
    return response
  }
  try {
    if (service.url === ui) {
      const html = await (await get(ui)).text()
      return (
        html.includes('Tasy Storage') &&
        html.includes('/src/main.jsx') &&
        html.includes('/@vite/client')
      )
    }
    const health = await (await get(api + '/actuator/health')).json()
    const docs = await (await get(api + '/v3/api-docs')).json()
    return (
      health.status === 'UP' &&
      Boolean(docs.paths?.['/api/v1/storage/upload']?.post)
    )
  } catch (error) {
    // Uma porta livre permite iniciar o serviço. Uma resposta diferente não é nossa aplicação.
    return error.cause?.code === 'ECONNREFUSED' ? null : false
  }
}

function startApi() {
  if (!existsSync(join(process.env.JAVA_HOME || '', 'bin', 'javac.exe'))) {
    throw Error('Instale o JDK 21 e configure JAVA_HOME.')
  }
  const registry =
    process.env.INTEGRATIONS_FILE ||
    join(homedir(), '.tasy-storage', 'dev', 'integrations.yml')
  if (!existsSync(resolve('backend', registry))) {
    throw Error('Arquivo de integrações ausente. Consulte docs/instalacao.md.')
  }
  return spawn(
    cmd,
    [
      '/d',
      '/c',
      'mvnw.cmd',
      '-B',
      '-ntp',
      'spring-boot:run',
      '-Dspring-boot.run.profiles=dev',
    ],
    {
      cwd: 'backend',
      stdio: 'inherit',
      env: { ...process.env, SERVER_ADDRESS: host, SERVER_PORT: String(port) },
    },
  )
}

function startUi() {
  if (!existsSync('frontend/node_modules')) {
    console.log('Instalando as dependências do frontend...')
    execFileSync(cmd, ['/d', '/c', 'npm.cmd', 'ci'], {
      cwd: 'frontend',
      stdio: 'inherit',
    })
  }
  if (!existsSync('frontend/node_modules/vite/bin/vite.js')) {
    throw Error('Vite ausente. Execute npm ci na pasta frontend.')
  }
  return spawn(
    process.execPath,
    [
      'node_modules/vite/bin/vite.js',
      '--host',
      host,
      '--port',
      String(uiPort),
      '--strictPort',
    ],
    {
      cwd: 'frontend',
      stdio: 'inherit',
      env: { ...process.env, VITE_API_URL: api },
    },
  )
}

function stop() {
  // O Maven inicia a JVM em um processo filho. Só encerre as árvores criadas por este BAT.
  for (const child of children) {
    if (!child.pid || child.exitCode !== null || child.signalCode !== null)
      continue
    try {
      execFileSync('taskkill.exe', ['/PID', String(child.pid), '/T', '/F'], {
        stdio: 'ignore',
      })
    } catch {
      // Ctrl+C também pode ter chegado diretamente ao serviço.
    }
  }
  children.clear()
}

async function launch() {
  if (
    port === uiPort ||
    [port, uiPort].some((p) => !Number.isInteger(p) || p < 1 || p > 65535)
  ) {
    throw Error(
      'SERVER_PORT e FRONTEND_PORT devem ser portas válidas e diferentes.',
    )
  }
  const services = [
    { name: 'API', url: api, start: startApi },
    { name: 'Interface', url: ui, start: startUi },
  ]
  for (const service of services) {
    const state = await ready(service)
    if (state === false)
      throw Error(`Endereço ocupado ou indisponível: ${service.url}`)
    if (state) {
      console.log(`${service.name} já está ativa em ${service.url}`)
      continue
    }
    console.log(`Iniciando ${service.name}...`)
    const child = service.start()
    children.add(child)
    child.on('error', (err) => {
      children.delete(child)
      console.error(err.message)
    })
    child.on('exit', () => children.delete(child))
    service.child = child
  }

  const deadline = Date.now() + 120000
  for (const service of services) {
    while (!(await ready(service))) {
      if (service.child && !children.has(service.child))
        throw Error(`${service.name} encerrou durante a inicialização.`)
      if (Date.now() >= deadline)
        throw Error(`Tempo de espera esgotado para ${service.url}`)
      await delay(750)
    }
  }
  console.log(`Swagger: ${api}/swagger-ui/index.html\nTela de testes: ${ui}`)
  if (children.size)
    console.log('Mantenha esta janela aberta. Use Ctrl+C para encerrar.')
  if (process.env.BROWSER !== 'none') {
    try {
      execFileSync(cmd, ['/d', '/c', 'start', ui], { stdio: 'ignore' })
    } catch {
      console.warn(`Abra a tela de testes em ${ui}`)
    }
  }
}

process.on('SIGINT', () => {
  stop()
  process.exit(0)
})
launch().catch((error) => {
  stop()
  console.error(error.message)
  process.exitCode = 1
})
