// Only the files listed here become public. Never copy service source or environment files.
import { copyFile, mkdir, readFile, writeFile } from 'node:fs/promises'
import { dirname, join } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const root = dirname(fileURLToPath(import.meta.url))
const escape = value => value.replaceAll('&', '&amp;').replaceAll('<', '&lt;')
  .replaceAll('>', '&gt;').replaceAll('"', '&quot;')
export const assets = ['icon.svg', 'sunrise.png', 'style.css', 'deletion.js']
export const pages = ['', 'privacy', 'terms', 'delete-account']

async function document(page, lang) {
  const raw = await readFile(join(root, 'legal', page + '-' + lang + '.txt'), 'utf8')
  const [header, ...sections] = escape(raw.trim()).split('\n\n')
  const [title, date] = header.split('\n')
  const content = sections.map(section => {
    const [first, ...body] = section.split('\n')
    return body.length ? `<h2>${first}</h2><p>${body.join(' ')}</p>` : `<p>${first}</p>`
  }).join('\n')
  return `<article><h1>${title}</h1><p class="date">${date}</p>${content}</article>`
}

function deletion(t, google) {
  return `<article>
    <h1>${t('Delete your Alarmoment account', 'Elimina tu cuenta de Alarmoment')}</h1>
    <p>${t('On your phone, sign in again and choose Groups → Account → Delete account. You can also delete it here without installing the app.', 'En el teléfono vuelve a iniciar sesión y elige Grupos → Cuenta → Eliminar cuenta. También puedes hacerlo aquí sin instalar la app.')}</p>
    <h2>${t('What gets deleted', 'Qué se elimina')}</h2>
    <p>${t('This permanently removes your account, login methods, shared alarms, check-ins, invitations, reports and blocks from the live service. Your groups end. Your partner may still see a notice for seven days or an old schedule until they reconnect.', 'Se borran permanentemente la cuenta, métodos de acceso, alarmas compartidas, retos con amigos, invitaciones, informes y bloqueos del servicio activo. Los grupos terminan. La otra persona puede ver un aviso durante siete días o el último horario hasta conectarse.')}</p>
    <p>${t('Personal alarms on the phone, original calendar events and your Google account are unaffected. Clear app storage to remove local copies. Service providers rotate backups separately.', 'Se conservan las alarmas personales, las citas originales y tu cuenta de Google. Borra los datos de la app para quitar las copias locales. Los proveedores rotan las copias de seguridad por separado.')}</p>
    <h2>${t('Verify your account', 'Verifica tu cuenta')}</h2>
    <p>${t('Only adults can have a Groups account. Use the name you chose for Groups. If you cannot sign in, contact support below. Never send your password or a check-in code.', 'Solo los adultos pueden tener una cuenta de Grupos. Usa tu nombre de Grupos. Si no puedes iniciar sesión, contacta con soporte al final de la página. Nunca envíes contraseñas ni códigos de retos.')}</p>
    <noscript>${t('Enable JavaScript for the online form or use the support contact below.', 'Activa JavaScript para usar el formulario o escribe al contacto de soporte.')}</noscript>
    <form id="remove" method="post" hidden>
      <label>${t('Username', 'Usuario')}<input type="text" id="handle" pattern="[A-Za-z][A-Za-z0-9_]{2,23}" required maxlength="24" autocapitalize="none" autocomplete="username" spellcheck="false"></label>
      <label id="password-field">${t('Password', 'Contraseña')}<input id="password" type="password" required minlength="12" maxlength="128" autocomplete="current-password"></label>
      ${google ? `<button type="button" id="switch">${t('Use my linked Google account', 'Usar mi cuenta de Google vinculada')}</button>
      <div id="google"></div>` : ''}
      <label class="check"><input type="checkbox" id="confirm" required>${t('I understand that my account and groups will be permanently deleted.', 'Entiendo que se eliminarán mi cuenta y mis grupos de forma permanente.')}</label>
      <button type="submit" id="delete">${t('Permanently delete account', 'Eliminar cuenta permanentemente')}</button>
    </form>
    <p id="status" tabindex="-1" role="status" aria-live="polite"></p>
  </article>
  <script src="/deletion.js" defer></script>`
}

export async function renderPage(page, lang, { support = '', google = false } = {}) {
  if (!pages.includes(page) || !['es', 'en'].includes(lang)) throw new Error('Unknown page')
  if (support && !/^[a-zA-Z0-9._+-]+@[a-zA-Z0-9.-]+[.][a-zA-Z]{2,63}$/.test(support))
    throw new Error('Set a public support address')
  const es = lang === 'es'
  const t = (en, spanish) => es ? spanish : en
  const base = es ? '/es/' : '/'
  const links = {
    privacy: t('Privacy policy', 'Política de privacidad'),
    terms: t('Group terms', 'Condiciones de grupos'),
    'delete-account': t('Delete account', 'Eliminar cuenta')
  }
  const nav = Object.entries(links).map(([key, name]) =>
    `<a href="${base + key}"${page === key ? ' aria-current="page"' : ''}>${name}</a>`).join('')
  let main
  if (page === 'delete-account') main = deletion(t, google)
  else if (page) main = await document(page, lang)
  else main = `<section class="cover">
      <h1>${t('One more step to wake up.', 'Un reto para despertar.')}</h1>
      <p>${t('Set an alarm or use your calendar. Solve a short challenge to stop the sound.', 'Crea una alarma o usa tu calendario. Resuelve un reto breve para apagar el sonido.')}</p>
      <img src="/sunrise.png" width="1440" height="448" alt="">
    </section>
    <article>
      <h2>${t('Start with a sound check', 'Empieza con una prueba de sonido')}</h2>
      <p>${t('On Android, open Settings → Alarm setup. Start the two-minute test and lock the screen. You can cancel it from Alarms.', 'En Android abre Ajustes → Configurar alarmas. Inicia la prueba de dos minutos y bloquea la pantalla. Puedes cancelarla en Alarmas.')}</p>
      <h2>${t('Keep personal alarms on your phone', 'Alarmas personales en tu teléfono')}</h2>
      <p>${t('Personal alarms work offline without an account. Calendar access is optional. Groups and friend codes are optional and only for adults. Each person chooses when to share.', 'Las alarmas personales funcionan sin conexión ni cuenta. El calendario es opcional. Los grupos y los códigos entre amigos son opcionales y solo para adultos. Cada persona decide cuándo compartir.')}</p>
    </article>`
  return `<!doctype html>
<html lang="${lang}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${page ? links[page] + ' · ' : ''}Alarmoment</title>
<link rel="icon" href="/icon.svg"><link rel="stylesheet" href="/style.css"></head>
<body><header><a class="brand" href="${base}"><img src="/icon.svg" width="42" height="42" alt="">Alarmoment</a>
<a hreflang="${es ? 'en' : 'es'}" href="${(es ? '/' : '/es/') + page}">${t('Español', 'English')}</a></header>
<nav aria-label="${t('Help', 'Ayuda')}">${nav}</nav>
<main>${main}</main>
<footer><strong>Alarmoment</strong>${support
    ? `<a href="mailto:${support}">${support}</a>`
    : t('Preview copy · Public contact pending', 'Borrador · Contacto público pendiente')}
<nav aria-label="${t('Account and data', 'Cuenta y datos')}">${nav}</nav></footer></body></html>`
}

export async function build(destination, options) {
  await mkdir(join(destination, 'es'), { recursive: true })
  for (const name of assets) await copyFile(join(root, 'site', name), join(destination, name))
  for (const lang of ['en', 'es']) {
    for (const page of pages) {
      const html = await renderPage(page, lang, options)
      await writeFile(join(destination, lang === 'es' ? 'es' : '', (page || 'index') + '.html'), html)
    }
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const support = process.env.ALARMOMENT_SUPPORT?.trim() || ''
  if (!support) console.warn('Preview only. Add ALARMOMENT_SUPPORT before Play submission.')
  await build(join(root, 'dist'), { support, google: Boolean(process.env.GOOGLE_CLIENT_ID?.trim()) })
}
