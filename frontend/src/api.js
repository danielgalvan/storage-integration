export function baseUrl(value) {
  let url
  try {
    url = new URL(value)
  } catch {
    throw Error('URL da API inválida.')
  }
  const local = ['localhost', '127.0.0.1', '[::1]'].includes(url.hostname)
  if (
    url.username ||
    url.password ||
    url.hash ||
    url.search ||
    !(url.protocol === 'https:' || (local && url.protocol === 'http:'))
  ) {
    throw Error('Use HTTPS ou HTTP em localhost, sem credenciais na URL.')
  }
  return url.href.replace(/\/+$/, '')
}

export function callApi(url, key, payload) {
  return request(url, key, payload ? 'upload' : 'status', payload)
}

export function testSession(url, key) {
  return request(url, key, 'test-session')
}

async function request(url, key, route, payload) {
  const root = baseUrl(url)
  if (!key.trim()) throw Error('Informe a API Key da integração.')
  const start = performance.now()
  let response
  try {
    response = await fetch(root + '/api/v1/storage/' + route, {
      method: route === 'status' ? 'GET' : 'POST',
      headers: {
        'X-API-Key': key.trim(),
        ...(payload ? { 'Content-Type': 'application/json' } : {}),
      },
      ...(payload ? { body: JSON.stringify(payload) } : {}),
      cache: 'no-store',
      credentials: 'omit',
      redirect: 'error',
      signal: AbortSignal.timeout(195000),
    })
  } catch {
    throw Error(
      payload
        ? 'Sem resposta da API. Verifique o resultado antes de reenviar.'
        : 'Verifique a URL, a rede e a configuração de CORS.',
    )
  }
  let data
  try {
    data = await response.json()
  } catch {
    data = null
  }
  const valid =
    data &&
    typeof data === 'object' &&
    (route !== 'status'
      ? typeof data.success === 'boolean'
      : data.backend === 'UP' || data.success === false)
  if (!valid)
    data = {
      success: false,
      message: 'Resposta inesperada da API. Confira o endereço informado.',
    }
  return {
    status: response.status,
    ok:
      response.ok &&
      (route === 'status' ? data.backend === 'UP' : data.success === true),
    elapsed: Math.round(performance.now() - start),
    data,
  }
}
