import { build } from 'esbuild'
import { readFile } from 'node:fs/promises'
import { dirname, join } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import { assets, pages, renderPage } from './build.mjs'

const root = dirname(fileURLToPath(import.meta.url))
const types = {
  'sound-check.mp4': 'video/mp4',
  'icon.svg': 'image/svg+xml',
  'sunrise.png': 'image/png',
  'style.css': 'text/css; charset=utf-8',
  'deletion.js': 'text/javascript; charset=utf-8'
}

export async function publicContent({ support, google = false }) {
  if (!support) throw new Error('Set ALARMOMENT_SUPPORT before deploying.')
  const content = {}
  for (const asset of assets) {
    if (!types[asset]) throw new Error('Missing public content type')
    const data = (await readFile(join(root, 'site', asset))).toString('base64')
    content['/' + asset] = { type: types[asset], data, encoding: 'base64' }
  }
  for (const lang of ['en', 'es']) {
    for (const page of pages) {
      content[(lang === 'es' ? '/es/' : '/') + page] = {
        type: 'text/html; charset=utf-8',
        data: await renderPage(page, lang, { support, google })
      }
    }
  }
  return content
}

// No .env files, database credentials, operator commands, migrations or tests
// are shipped. The runtime receives the database connection directly from Neon.
if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const content = await publicContent({
    support: process.env.ALARMOMENT_SUPPORT?.trim(),
    google: Boolean(process.env.GOOGLE_CLIENT_ID?.trim())
  })
  await build({
    stdin: {
      contents: "import { makeFunction } from './neon.mjs'; export default makeFunction(" + JSON.stringify(content) + ")",
      resolveDir: root
    },
    bundle: true, platform: 'node', target: 'node24', format: 'esm',
    banner: { js: "import { createRequire } from 'node:module'; const require = createRequire(import.meta.url);" },
    external: ['pg-native'], outfile: join(root, 'dist', 'neon', 'index.mjs')
  })
}
