import { randomBytes } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { database } from '../store.mjs'
import { bridge } from '../bridge.mjs'

const schemaFiles = ['001-init.sql', '002-cloud-backups.sql', '003-accountability.sql', '004-premium-ai.sql', '006-push-messages.sql']
const bootstrap = schemaFiles.map(file => readFileSync(new URL('../migrations/' + file, import.meta.url), 'utf8')).join('\n')

export async function testDatabase(t) {
  const port = Number(process.env.ALARMOMENT_TEST_PORT)
  if (!Number.isInteger(port) || port <= 1024 || port > 65535 || !process.env.POSTGRES_PASSWORD) {
    throw new Error('Run npm test to start an isolated test database')
  }
  const schema = 'test_' + randomBytes(12).toString('hex')
  const options = { host: '127.0.0.1', port, database: 'alarmoment_test', user: 'postgres',
    password: process.env.POSTGRES_PASSWORD, options: '-c search_path=' + schema }
  const store = database(options)
  t.after(store.close)
  await store.run('CREATE SCHEMA ' + schema)
  await store.run(bootstrap)
  return { store, connect: () => {
    const second = database(options)
    t.after(second.close)
    return second
  } }
}

export async function testService(t, options = {}) {
  const { store } = await testDatabase(t)
  return bridge({ store, ...options })
}
