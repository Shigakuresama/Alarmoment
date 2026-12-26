import { database } from './store.mjs'
import { handler, json } from './http.mjs'
import { hostedOptions, pushOptions } from './host.mjs'
import { anthropicModel } from './model.mjs'
import { firebase } from './push.mjs'

const apiRoutes = new Map([['/health', 'health'], ['/v1', 'v1'], ['/api/deletion', 'deletion']])
const headers = {
  'x-content-type-options': 'nosniff',
  'x-frame-options': 'DENY',
  'cross-origin-opener-policy': 'same-origin-allow-popups',
  'referrer-policy': 'strict-origin-when-cross-origin',
  'permissions-policy': 'camera=(), microphone=(), geolocation=()',
  'content-security-policy': [
    "default-src 'self'", "base-uri 'none'", "object-src 'none'", "frame-ancestors 'none'",
    "form-action 'none'", 'frame-src https://accounts.google.com/gsi/',
    "script-src 'self' https://accounts.google.com/gsi/client",
    "connect-src 'self' https://accounts.google.com/gsi/",
    "style-src 'self' https://accounts.google.com/gsi/style", "style-src-attr 'unsafe-inline'",
    "img-src 'self' data: https://*.googleusercontent.com"
  ].join('; ')
}

// A single byte range lets mobile browsers seek without downloading the whole recording.
function video(request, bytes) {
  const size = bytes.byteLength
  const common = {
    ...headers, 'content-type': 'video/mp4', 'accept-ranges': 'bytes',
    'cache-control': 'public, max-age=900'
  }
  const range = request.method === 'GET' && /^bytes=(\d*)-(\d*)$/.exec(request.headers.get('range') || '')
  if (!range || !(range[1] || range[2])) {
    return new Response(request.method === 'HEAD' ? null : bytes,
      { headers: { ...common, 'content-length': String(size) } })
  }
  const start = range[1] ? Number(range[1]) : Math.max(0, size - Number(range[2]))
  const end = range[1] && range[2] ? Math.min(size - 1, Number(range[2])) : size - 1
  if (start > end) {
    return new Response(null, { status: 416, headers: { ...common, 'content-range': 'bytes */' + size } })
  }
  return new Response(bytes.subarray(start, end + 1), { status: 206, headers: {
    ...common, 'content-range': `bytes ${start}-${end}/${size}`, 'content-length': String(end - start + 1)
  } })
}

function connect() {
  const { connection, clientId } = hostedOptions(process.env)
  // Without a key, everything else works and the AI actions answer that they are off.
  const key = process.env.ANTHROPIC_API_KEY?.trim()
  return { store: database(connection), clientId, model: key ? anthropicModel(key) : undefined,
    push: firebase(pushOptions(process.env)) }
}

// Serve only the generated public files. Even the privacy page of a sleeping
// database remains accessible without starting Postgres or checking a session.
export function makeFunction(content, initialize = connect) {
  const files = new Map(Object.entries(content))
  let service
  return {
    async fetch(request) {
      try {
        const path = new URL(request.url).pathname
        const route = apiRoutes.get(path)
        if (route) {
          service ??= handler(initialize())
          return await service(request, route)
        }
        const file = files.get(path === '/es' ? '/es/' : path)
        if (!file) return json(404, { error: 'missing' })
        if (!['GET', 'HEAD'].includes(request.method))
          return new Response(null, { status: 405, headers: { allow: 'GET, HEAD' } })
        const body = file.encoding ? Buffer.from(file.data, file.encoding) : file.data
        if (file.type === 'video/mp4') return video(request, body)
        return new Response(request.method === 'HEAD' ? null : body, { headers: {
          ...headers, 'content-type': file.type,
          'cache-control': file.type.startsWith('text/html') ? 'no-cache' : 'public, max-age=900'
        } })
      } catch {
        return json(503, { error: 'unavailable' })
      }
    }
  }
}
