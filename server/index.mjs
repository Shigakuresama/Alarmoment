import { createServer } from 'node:http'
import { resolve } from 'node:path'
import { pathToFileURL } from 'node:url'
import { bridge } from './bridge.mjs'
import { Problem, requireThat } from './clock.mjs'

function send(res, status, data) {
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store',
    'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'no-referrer'
  })
  res.end(JSON.stringify(data))
}

function limiter() {
  const buckets = new Map()
  return (peer, kind, max) => {
    const time = Date.now()
    const key = kind + ':' + peer
    let item = buckets.get(key)
    if (!item || item.until <= time) {
      if (buckets.size >= 4096) {
        for (const [id, value] of buckets) if (value.until <= time) buckets.delete(id)
        requireThat(buckets.size < 4096, 'slow', 429)
      }
      item = { count: 0, until: time + 60000 }
      buckets.set(key, item)
    }
    requireThat(++item.count <= max, 'slow', 429)
  }
}

async function body(req) {
  requireThat(req.headers['content-type']?.split(';')[0]?.trim().toLowerCase() === 'application/json', 'json', 415)
  const limit = 192 * 1024
  requireThat(Number(req.headers['content-length'] ?? 0) <= limit, 'large', 413)
  let size = 0
  const parts = []
  for await (const chunk of req) {
    size += chunk.length
    requireThat(size <= limit, 'large', 413)
    parts.push(chunk)
  }
  try { return JSON.parse(Buffer.concat(parts).toString('utf8')) } catch { throw new Problem('json') }
}

export function httpService(options) {
  const app = bridge(options)
  const check = limiter()
  const server = createServer({ requestTimeout: 15000, headersTimeout: 10000 }, async (req, res) => {
    try {
      const peer = req.socket.remoteAddress
      check(peer,'all',480)
      requireThat(!req.headers.origin, 'native_client', 403)
      if (req.method === 'GET' && req.url === '/health')
        return send(res,200,{ ok: true, protocol: 1, google: app.google })
      requireThat(req.url === '/v1' && req.method === 'POST','missing',404)
      const input = await body(req)
      if (['register','login','google','googleChallenge'].includes(input?.action)) check(peer, 'auth', 15)
      else if (!['sync','publish'].includes(input?.action)) check(peer, 'write', 75)
      const token = req.headers.authorization?.match(/^Bearer ([\w-]{43})$/)?.[1] ?? ''
      requireThat(!req.headers.authorization || token, 'session', 401)
      const answer = await app.request(input, token)
      send(res, 200, answer)
    } catch (error) {
      if (error instanceof Problem) send(res, error.status, { error: error.message })
      else send(res, 500, { error: 'internal' })
    }
  })
  server.once('close', () => app.close())
  return server
}

if (process.argv[1] && pathToFileURL(resolve(process.argv[1])).href === import.meta.url) {
  process.umask(0o077)
  const port = Number(process.env.PORT || 8787)
  const host = process.env.BIND || '127.0.0.1'
  const file = resolve(process.env.BRIDGE_DB || 'data/bridge.sqlite')
  const service = httpService({ file, clientId: process.env.GOOGLE_CLIENT_ID })
  service.once('error', error => {
    console.error(error.code === 'EADDRINUSE'
      ? 'This port is already in use. If Bridge is running, use its open window.'
      : 'The sharing server could not open its listening port.')
    process.exitCode = 1
    service.close()
  })
  service.listen(port, host, () => console.log(`Bridge Alarm listening on ${host}:${port}`))
  for (const signal of ['SIGINT','SIGTERM']) process.once(signal, () => service.close())
}
