import { isIP } from 'node:net'
import { bridge } from './bridge.mjs'
import { Problem, requireThat } from './clock.mjs'
import { termsVersion } from './auth.mjs'

const maxBody = 192 * 1024
const authActions = new Set(['prepareRestore', 'restore', 'register', 'login', 'google', 'googleChallenge', 'deleteWithPassword', 'deleteWithGoogle'])
const deletionActions = new Set(['deleteWithPassword', 'deleteWithGoogle', 'googleChallenge'])

export function json(status, data) {
  return Response.json(data, { status, headers: {
    'cache-control': 'private, no-store',
    'x-content-type-options': 'nosniff',
    'referrer-policy': 'no-referrer',
    'content-security-policy': "default-src 'none'; frame-ancestors 'none'"
  } })
}

async function body(request) {
  const type = request.headers.get('content-type')?.split(';')[0]?.trim().toLowerCase()
  requireThat(type === 'application/json', 'json', 415)
  requireThat(Number(request.headers.get('content-length') ?? 0) <= maxBody, 'large', 413)
  requireThat(request.body, 'json')
  let size = 0
  const parts = []
  for await (const chunk of request.body) {
    size += chunk.length
    requireThat(size <= maxBody, 'large', 413)
    parts.push(chunk)
  }
  try {
    return JSON.parse(Buffer.concat(parts).toString('utf8'))
  } catch {
    throw new Problem('json')
  }
}

// Vercel overwrites this header at its edge. Do not trust arbitrary forwarded headers on another host.
function peer(request) {
  const address = request.headers.get('x-vercel-forwarded-for')?.split(',')[0].trim()
  requireThat(address && isIP(address), 'unavailable', 503)
  return address
}

export function handler(options) {
  const app = bridge(options)
  const store = options.store
  return async (request, route) => {
    try {
      const origin = request.headers.get('origin')
      const web = route === 'deletion'
      if (web) {
        requireThat(origin && origin === new URL(request.url).origin && origin.startsWith('https://'), 'origin', 403)
        requireThat(!request.headers.has('authorization'), 'session', 401)
      } else requireThat(!origin, 'native_client', 403)
      if (route === 'health' && request.method === 'GET') {
        await store.limit(peer(request), null, Date.now())
        return json(200, { ok: true, protocol: 1, google: app.google, terms: termsVersion })
      }
      requireThat((route === 'v1' || web) && request.method === 'POST', 'missing', 404)
      const input = await body(request)
      const action = input?.action
      if (web) requireThat(deletionActions.has(action), 'missing', 404)
      else requireThat(!['deleteWithPassword', 'deleteWithGoogle'].includes(action), 'missing', 404)
      const kind = authActions.has(action) ? 'auth' : ['sync', 'publish'].includes(action) ? null : 'write'
      await store.limit(peer(request), kind, Date.now())
      const authorization = request.headers.get('authorization')
      const token = authorization?.match(/^Bearer ([\w-]{43})$/)?.[1] ?? ''
      requireThat(!authorization || token, 'session', 401)
      return json(200, await app.request(input, token))
    } catch (error) {
      if (error instanceof Problem) return json(error.status, { error: error.message })
      // Database errors can include user data. Never log the exception or the request.
      return json(503, { error: 'unavailable' })
    }
  }
}
