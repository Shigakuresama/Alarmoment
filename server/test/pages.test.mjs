import test from 'node:test'
import assert from 'node:assert/strict'
import { mkdtemp, readdir, readFile, rm } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { build, renderPage } from '../build.mjs'

test('English and Spanish legal pages contain the same text as Android and a public contact', async () => {
  const support = 'support@example.invalid'
  for (const lang of ['en', 'es']) {
    for (const page of ['privacy', 'terms']) {
      const file = await readFile(new URL('../legal/' + page + '-' + lang + '.txt', import.meta.url), 'utf8')
      const html = await renderPage(page, lang, { support })
      assert.ok(html.includes('mailto:' + support))
      for (const line of file.trim().split('\n')) if (line) assert.ok(html.includes(line))
      assert.equal(html.includes('Preview copy'), false)
      assert.ok(html.includes('delete-account'))
      assert.equal(html.includes('<script'), false)
    }
  }
})

test('credentials stay out of URLs, Google is optional and form controls have explicit consent', async () => {
  const preview = await renderPage('delete-account', 'en')
  assert.match(preview, /Public contact pending/)
  assert.match(preview, /type="checkbox" id="confirm" required/)
  assert.doesNotMatch(preview, /id="switch"/)
  assert.match(preview, /method="post" hidden/)
  const hosted = await renderPage('delete-account', 'es', {google:true})
  assert.match(hosted, /id="switch"/)
  assert.doesNotMatch(hosted, /https?:\/\//)
  await assert.rejects(renderPage('', 'en', {support:'invalid"><input>'}))
})

test('only public pages and static assets are copied to the web directory', async t => {
  const out = await mkdtemp(join(tmpdir(),'alarmoment-pages-'))
  t.after(() => rm(out,{recursive:true,force:true}))
  await build(out, {})
  const html = ['delete-account.html','index.html','privacy.html','sound-check.html','terms.html']
  assert.deepEqual((await readdir(out)).sort(),[...html,'es','style.css','sound-check.mp4','icon.svg','sunrise.png','deletion.js'].sort())
  assert.deepEqual((await readdir(join(out,'es'))).sort(),html)
})
