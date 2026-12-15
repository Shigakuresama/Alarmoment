import { database } from './store.mjs'
import { handler, json } from './http.mjs'
import { hostedOptions } from './host.mjs'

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

function connect() {
  const { connection, clientId } = hostedOptions(process.env)
  return { store: database(connection), clientId }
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
