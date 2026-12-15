import { attachDatabasePool } from '@vercel/functions'
import { database } from './store.mjs'
import { handler, json } from './http.mjs'

let service

export function hostedOptions(env) {
  const url = new URL(env.DATABASE_URL)
  if (!['postgres:', 'postgresql:'].includes(url.protocol) || !url.hostname.endsWith('.neon.tech') ||
      !url.username || !url.password || url.pathname.length < 2) throw new Error('Configure a dedicated Neon database')
  // Select TLS explicitly. Reject local socket, certificate file and other connection overrides.
  const clientId = env.GOOGLE_CLIENT_ID?.trim() || ''
  if (clientId && !/^[a-z0-9-]+\.apps\.googleusercontent\.com$/.test(clientId)) throw new Error('Invalid web client ID')
  return {
    clientId,
    connection: {
      user: decodeURIComponent(url.username), password: decodeURIComponent(url.password),
      host: url.hostname, port: Number(url.port || 5432), database: decodeURIComponent(url.pathname.slice(1)),
      ssl: { rejectUnauthorized: true }, enableChannelBinding: true
    }
  }
}

function initialize() {
  const { connection, clientId } = hostedOptions(process.env)
  const store = database(connection)
  attachDatabasePool(store.pool)
  return handler({ store, clientId })
}

export function endpoint(route) {
  return {
    async fetch(request) {
      try {
        service ??= initialize()
        return await service(request, route)
      } catch {
        return json(503, { error: 'unavailable' })
      }
    }
  }
}
