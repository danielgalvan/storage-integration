import { randomBytes, createHash } from 'node:crypto'

const key = randomBytes(32).toString('base64url')
const hash = createHash('sha256').update(key).digest('hex')
console.log('X-API-Key (entregue uma vez, por canal seguro)\n' + key)
console.log('api-key-hash (somente este valor vai no YAML)\n' + hash)
