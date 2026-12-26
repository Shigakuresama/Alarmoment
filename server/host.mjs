import { createPrivateKey } from 'node:crypto'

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

// FIREBASE_ACCOUNT is private: the key that may send messages. FIREBASE_APPS is what the apps need to register
// with the same project. A mistake in either turns off messages, never the service: phones then check in more often.
export function pushOptions(env) {
  const account = env.FIREBASE_ACCOUNT?.trim(), apps = env.FIREBASE_APPS?.trim()
  if (!account && !apps) return
  try {
    const { project_id: project, client_email: email, private_key: pem, private_key_id: keyId } = JSON.parse(account)
    const { key: publicKey, apps: ids } = JSON.parse(apps)
    const known = Object.entries(ids)
    const fits = (value, pattern) => typeof value === 'string' && pattern.test(value)
    if (!fits(project, /^[a-z][a-z0-9-]{4,29}$/) || !fits(email, /^[\w.-]+@[\w.-]+\.gserviceaccount\.com$/) ||
        !fits(publicKey, /^[\w-]{20,60}$/) || !known.length ||
        !known.every(([name, id]) => fits(name, /^[a-z][\w.]+$/) && fits(id, /^1:\d+:android:[0-9a-f]+$/))) throw new Error()
    return { project, email, keyId, key: createPrivateKey(pem),
      settings: { project, key: publicKey, apps: Object.fromEntries(known) } }
  } catch {
    console.warn('Push messages are off. Check FIREBASE_ACCOUNT and FIREBASE_APPS.')
  }
}
