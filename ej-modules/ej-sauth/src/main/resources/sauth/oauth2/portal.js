'use strict'
const byId = (id) => document.getElementById(id)
const submit = (endpoint, fields) => fetch('./' + endpoint, {
  method: 'POST', headers: { 'X-Easy4j-SSO': '1' },
  body: new URLSearchParams(fields), redirect: 'error', credentials: 'same-origin'
})

/**
 * 登录页面只接收授权服务返回的展示策略。挑战答案和登录凭据由同源表单提交，
 * 不写入 URL、本地缓存或第三方资源。授权页登录后重新发起原请求，由服务端决定跳转。
 */
async function setupLogin () {
  const form = byId('sign-in')
  const fields = byId('fields')
  const action = byId('submit')
  const error = byId('login-error')
  const username = byId('username')
  const identifier = byId('identifier')
  const password = byId('password')
  const tenant = byId('tenant')
  const nextPassword = byId('new-password')
  const confirmation = byId('confirm-password')
  const emailCode = byId('email-code')
  const sendCode = byId('send-code')
  const notice = byId('email-notice')
  const captcha = byId('captcha')
  const slider = byId('slider')
  const names = { username: '账号', email: '邮箱', phone: '手机号', idCard: '身份证号' }
  const options = async path => {
    const response = await fetch('./' + path, { cache: 'no-store', credentials: 'same-origin', redirect: 'error' })
    if (!response.ok) throw new Error()
    return response.json()
  }

  let policy
  let emailMode = false
  let expired = false
  let busy = false
  let challengeId = ''
  let cooldown = 0
  let countdown
  /*
   * 仅在完整加载登录策略后才启用表单。策略读取失败时不能降级到无校验的登录。
   */
  try {
    policy = await options('login-options')
    if (!Array.isArray(policy.identifiers) || !policy.identifiers.length ||
      policy.identifiers.some(key => !Object.hasOwn(names, key))) throw new Error()
  } catch {
    error.textContent = '无法加载登录方式，请检查网络后重试。'
    action.type = 'button'
    action.disabled = false
    action.textContent = '重新加载'
    action.onclick = () => location.reload()
    return
  }

  if (document.body.dataset.tenant) {
    tenant.value = document.body.dataset.tenant
    tenant.readOnly = true
    byId('optional').textContent = '应用所属租户'
  }
  for (const key of policy.identifiers) identifier.add(new Option(names[key], key))
  if (policy.identifiers.length === 1) identifier.value = policy.identifiers[0]
  byId('methods').hidden = !policy.emailCode
  byId('challenge').hidden = !policy.captcha && !policy.slider
  byId('captcha-group').hidden = !policy.captcha
  byId('slider-group').hidden = !policy.slider
  captcha.disabled = !policy.captcha
  slider.disabled = !policy.slider
  byId('password-rule').textContent = policy.passwordRule

  function displayIdentifier () {
    const key = emailMode ? 'email' : identifier.value
    const description = key ? names[key] : policy.identifiers.map(id => names[id]).join('、')
    byId('identifier-label').textContent = names[key] || '登录标识'
    username.type = key === 'email' ? 'email' : 'text'
    username.maxLength = key === 'email' || (!key && policy.identifiers.includes('email')) ? 254 : 128
    username.inputMode = key === 'phone' ? 'tel' : key === 'email' ? 'email' : 'text'
    username.placeholder = key ? '请输入' + description : '请输入登录标识'
    byId('identifier-help').textContent = key ? '' : description
  }

  function displayAction () {
    const remaining = Math.ceil((cooldown - Date.now()) / 1000)
    sendCode.disabled = busy || remaining > 0
    sendCode.textContent = remaining > 0 ? remaining + ' 秒后重发' : '发送验证码'
    if (remaining <= 0) clearInterval(countdown)
    fields.disabled = busy
    action.disabled = busy
    action.textContent = busy ? '请稍候…' : expired ? '更新密码并登录' : '登录'
  }

  function changePassword (required) {
    expired = required
    const change = byId('change-password')
    change.hidden = change.disabled = !required
    byId('password-label').textContent = required ? '当前密码' : '密码'
    nextPassword.value = confirmation.value = ''
    confirmation.setCustomValidity('')
    displayAction()
  }

  function togglePassword (show) {
    password.type = show ? 'text' : 'password'
    byId('reveal').setAttribute('aria-pressed', String(show))
    byId('reveal').setAttribute('aria-label', show ? '隐藏密码' : '显示密码')
  }

  function mode (email) {
    emailMode = email
    identifier.hidden = email || policy.identifiers.length === 1
    byId('use-password').setAttribute('aria-pressed', String(!email))
    byId('use-email').setAttribute('aria-pressed', String(email))
    byId('email-group').hidden = emailCode.disabled = !email
    byId('password-group').hidden = password.disabled = email
    if (email && !username.value.includes('@')) username.value = ''
    password.value = emailCode.value = notice.textContent = error.textContent = ''
    changePassword(false)
    togglePassword(false)
    displayIdentifier()
  }

  function updateSlider () {
    byId('percent').textContent = slider.value + '%'
  }

  /*
   * 发送邮件与登录分别消耗挑战，失败和网络中断时也必须换新。清空旧答案后才取新图；
   * 没有可用挑战时允许手动重试，但不向服务端提交凭据。
   */
  async function refreshChallenge () {
    if (!policy.captcha && !policy.slider) return
    challengeId = captcha.value = ''
    slider.value = '0'
    updateSlider()
    const images = []
    if (policy.captcha) images.push(['captchaImage', byId('captcha-image')])
    if (policy.slider) images.push(['sliderImage', byId('slider-image')])
    for (const [, image] of images) image.removeAttribute('src')
    try {
      const result = await options('challenge')
      if (!result.challengeId) throw new Error()
      await Promise.all(images.map(async ([field, image]) => {
        if (!result[field]?.startsWith('data:image/png;base64,')) throw new Error()
        image.src = result[field]
        await image.decode()
      }))
      challengeId = result.challengeId
    } catch {
      error.textContent = '验证图片加载失败，请点击“换一组”重试。'
    }
  }

  const refresh = async () => {
    if (busy) return
    busy = true
    displayAction()
    error.textContent = ''
    await refreshChallenge()
    busy = false
    displayAction()
  }

  const failures = {
    invalid_challenge: '图形或滑块验证未通过，请重新验证。',
    invalid_credentials: '请检查登录标识、密码和所属租户编号。',
    password_expired: '密码已过期，请输入当前密码并设置新密码。',
    password_policy: '请按密码规则设置新的密码。',
    too_many_attempts: '尝试次数过多，请稍后再试。',
    email_unavailable: '暂时无法发送邮件，请稍后再试。',
    invalid_request: '请检查登录信息和所属租户编号。'
  }

  async function authenticate (send) {
    if (busy) return
    if (!username.reportValidity() || !tenant.reportValidity()) return
    if (policy.captcha || policy.slider) {
      if (!challengeId) return refresh()
      if (policy.captcha && !captcha.reportValidity()) return
      if (policy.slider && slider.value === '0') {
        error.textContent = '请拖动滑块，对准图中标记中心。'
        slider.focus()
        return
      }
    }
    const body = new FormData(form)
    if (challengeId) body.set('challenge_id', challengeId)
    if (send) body.delete('email_code')
    else if (emailMode) body.set('identifier', 'email')
    else if (identifier.value) body.set('identifier', identifier.value)
    busy = true
    displayAction()
    error.textContent = ''
    try {
      const response = await submit(send ? 'email-code' : 'login', body)
      if (response.status === 204) {
        if (!send) {
          location.reload()
          return
        }
        cooldown = Date.now() + policy.resendSeconds * 1000
        clearInterval(countdown)
        countdown = setInterval(displayAction, 1000)
        emailCode.value = ''
        notice.textContent = '若邮箱已绑定，请查收验证码。' + (challengeId ? '登录时需再次完成安全验证。' : '')
      } else {
        const code = (await response.json().catch(() => ({}))).error
        error.textContent = Object.hasOwn(failures, code) ? failures[code] : '暂时无法完成操作，请稍后再试。'
        if (!send && code === 'password_expired') {
          if (emailMode) error.textContent = '密码已过期，请切换至密码登录并更新密码。'
          else changePassword(true)
        }
        if (emailMode && code === 'invalid_credentials') {
          error.textContent = '请检查邮箱、验证码和所属租户编号。'
          emailCode.value = ''
        }
      }
    } catch {
      error.textContent = '连接失败，请检查网络后重试。'
    } finally {
      password.value = nextPassword.value = confirmation.value = ''
      togglePassword(false)
    }
    await refreshChallenge()
    busy = false
    displayAction()
    if (send && !error.textContent) emailCode.focus()
    else if (expired) password.focus()
  }

  byId('reveal').onclick = () => togglePassword(password.type === 'password')
  byId('use-password').onclick = () => { if (emailMode) mode(false) }
  byId('use-email').onclick = () => { if (!emailMode) mode(true) }
  byId('refresh').onclick = byId('new-captcha').onclick = refresh
  slider.oninput = updateSlider
  sendCode.onclick = () => authenticate(true)
  username.oninput = tenant.oninput = () => {
    if (expired) changePassword(false)
    emailCode.value = notice.textContent = error.textContent = ''
  }
  identifier.onchange = () => {
    username.oninput()
    displayIdentifier()
  }
  nextPassword.oninput = confirmation.oninput = () => confirmation.setCustomValidity('')
  form.onsubmit = event => {
    event.preventDefault()
    if (expired && nextPassword.value !== confirmation.value) {
      confirmation.setCustomValidity('两次输入的新密码不一致。')
      confirmation.reportValidity()
      return
    }
    authenticate(false)
  }
  mode(false)
  await refresh()
}

if (document.body.dataset.screen === 'login') {
  setupLogin()
} else {
  document.title = '应用工作台 · ' + document.title
  const status = byId('status')
  const search = byId('search')
  const cards = byId('cards')
  const tenant = byId('tenant-label')
  const make = (tag, cls, text) => {
    const el = document.createElement(tag)
    el.className = cls
    if (text) el.textContent = text
    return el
  }
  const first = value => Array.from(value || '?')[0].toUpperCase()
  const canOpen = value => {
    try {
      const uri = new URL(value)
      return !uri.username && !uri.password && (uri.protocol === 'https:' ||
        (uri.protocol === 'http:' && ['localhost', '127.0.0.1', '[::1]'].includes(uri.hostname)))
    } catch { return false }
  }
  const render = data => {
    const filter = search.value.trim().toLowerCase()
    const apps = data.applications.filter(item => [item.name, item.code].some(v => v.toLowerCase().includes(filter)))
    byId('count').textContent = String(apps.length)
    cards.replaceChildren()
    status.textContent = apps.length ? '' : filter ? '没有匹配的应用。' : '还没有可用应用，请联系管理员授权。'
    for (const [index, app] of apps.entries()) {
      const available = canOpen(app.entryUrl)
      const card = make(available ? 'a' : 'div', 'card')
      if (available) {
        const params = new URLSearchParams({ app: app.code, tenant_id: data.tenantId })
        card.href = './launch?' + params.toString()
      }
      const mark = make('span', 'mark color-' + (index % 4), first(app.name))
      if (/^\/e4j\/files\/[0-9a-f]{32}$/.test(app.iconUrl)) {
        const icon = new Image()
        icon.alt = ''
        icon.addEventListener('load', () => mark.replaceChildren(icon))
        icon.src = '../' + app.iconUrl.slice(1)
      }
      const title = make('div', 'title')
      title.append(mark, make('h3', '', app.name))
      card.append(title, make('p', '', app.description || app.code))
      const foot = make('div', 'card-foot')
      foot.append(make('span', '', app.code), make('strong', '', available ? '进入应用  ↗' : '暂无安全入口'))
      card.append(foot)
      cards.append(card)
    }
  }
  byId('logout').addEventListener('click', async () => {
    try {
      const result = await submit('logout', {})
      if (!result.ok) throw new Error()
      location.replace('./login')
    } catch {
      status.textContent = '未能退出，请重试。'
    }
  })
  fetch('./apps', { credentials: 'same-origin', cache: 'no-store' }).then(async response => {
    if (response.status === 401) return location.replace('./login')
    if (!response.ok) throw new Error()
    const data = await response.json()
    byId('name').textContent = data.name
    byId('avatar').textContent = first(data.name)
    tenant.textContent = '租户 ' + data.tenantId + '  /  ' + data.username
    search.addEventListener('input', () => render(data))
    render(data)
  }).catch(() => { status.textContent = '应用加载失败，请刷新后重试。' })
}
window.addEventListener('pageshow', event => { if (event.persisted) location.reload() })
