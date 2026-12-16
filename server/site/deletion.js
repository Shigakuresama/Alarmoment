// No account information in URLs, storage, analytics or console output.
(() => {
  const t = (en, es) => document.documentElement.lang === 'es' ? es : en
  const element = id => document.getElementById(id)
  const form = element('remove')
  const password = element('password')
  const username = element('handle')
  const submit = element('delete')
  const toggle = element('switch')
  const status = element('status')
  let googleMode = false
  let credential = ''
  let pending = false
  let script
  let generation = 0

  const post = async body => {
    const response = await fetch('/api/deletion', {
      method: 'POST', headers: { 'content-type': 'application/json' },
      body: JSON.stringify(body), credentials: 'omit', cache: 'no-store',
      mode: 'same-origin', redirect: 'error', signal: AbortSignal.timeout(20000)
    })
    if (!response.ok) throw new Error(String(response.status))
    return response.json()
  }

  const inform = message => {
    status.textContent = message
    if (message) status.focus()
  }

  const resetIdentity = () => {
    ++generation
    password.value = ''
    password.required = !googleMode
    password.disabled = googleMode
    element('password-field').hidden = googleMode
    element('confirm').checked = false
    if (toggle) {
      element('google').replaceChildren()
      toggle.textContent = googleMode ? t('Use password', 'Usar contraseña')
        : t('Use my linked Google account', 'Usar mi cuenta de Google vinculada')
    }
    credential = ''
    submit.disabled = pending || googleMode
  }

  function loadGoogle() {
    if (!script) script = new Promise((resolve, reject) => {
      const tag = document.createElement('script')
      tag.src = 'https://accounts.google.com/gsi/client'
      tag.onload = resolve
      tag.onerror = () => { script = null; reject(new Error('Google unavailable')) }
      document.head.appendChild(tag)
    })
    return script
  }

  // Google code only loads after the person explicitly chooses this sign-in method.
  toggle?.addEventListener('click', async () => {
    if (pending) return
    googleMode = !googleMode
    resetIdentity()
    inform('')
    if (!googleMode) return
    const attempt = generation
    try {
      const [{clientId, nonce}] = await Promise.all([post({action:'googleChallenge'}), loadGoogle()])
      if (generation !== attempt) return
      window.google.accounts.id.initialize({
        client_id: clientId, nonce, auto_select: false,
        callback: result => {
          if (generation !== attempt || !result.credential || pending) return
          credential = result.credential
          submit.disabled = false
          inform(t('Google account selected. Check your username before deleting.', 'Cuenta de Google elegida. Revisa tu usuario antes de eliminar la cuenta.'))
        }
      })
      window.google.accounts.id.renderButton(element('google'), { type: 'standard', size: 'large' })
    } catch {
      if (generation !== attempt) return
      googleMode = false
      resetIdentity()
      inform(t('Google is unavailable. Please try again later.', 'Google no está disponible. Inténtalo más tarde.'))
    }
  })

  form.addEventListener('submit', async event => {
    event.preventDefault()
    if (pending || !form.reportValidity() || !element('confirm').checked || (googleMode && !credential)) return
    pending = true
    submit.disabled = true
    if (toggle) toggle.disabled = true
    const identity = googleMode ? { action:'deleteWithGoogle', credential } :
      { action:'deleteWithPassword', password:password.value }
    const name = username.value.trim()
    resetIdentity()
    username.readOnly = true
    inform(t('Checking your request…', 'Comprobando tu solicitud…'))
    try {
      const response = await post({ ...identity, name, confirm:true })
      if (response.signedOut !== true) throw new Error('unconfirmed')
      username.value = ''
      form.hidden = true
      inform(t('Your Alarmoment account and its backup have been deleted. Groups you organized have ended.', 'Se eliminaron tu cuenta de Alarmoment y su copia. Se cerraron los grupos que organizabas.'))
    } catch (error) {
      if (error.message === '401' || error.message === '400')
        inform(t('Check your username and sign in again.', 'Revisa tu usuario y vuelve a identificarte.'))
      else if (error.message === '429')
        inform(t('Wait a minute before trying again.', 'Espera un minuto antes de volver a intentarlo.'))
      else inform(t('Deletion could not be confirmed. Check your account or contact support before trying again.',
        'No se pudo confirmar la eliminación. Revisa tu cuenta o contacta con soporte antes de repetir la solicitud.'))
    } finally {
      googleMode = false
      pending = false
      username.readOnly = false
      if (toggle) toggle.disabled = false
      resetIdentity()
    }
  })

  window.addEventListener('pagehide', () => {
    googleMode = false
    username.value = ''
    resetIdentity()
  })
  form.hidden = false
})()
