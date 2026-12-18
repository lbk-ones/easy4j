'use strict'
const byId = (id) => document.getElementById(id)
const submit = (endpoint, fields) => fetch('./' + endpoint, {
  method: 'POST', headers: { 'X-Easy4j-SSO': '1' },
  body: new URLSearchParams(fields), redirect: 'error', credentials: 'same-origin'
})
if (document.body.dataset.screen === 'login') {
  const form = byId('sign-in')
  const password = byId('password')
  const tenant = byId('tenant')
  if (document.body.dataset.tenant) {
    tenant.value = document.body.dataset.tenant
    tenant.readOnly = true
    byId('optional').textContent = '应用所属租户'
  }
  byId('reveal').addEventListener('click', function () {
    const show = password.type === 'password'
    password.type = show ? 'text' : 'password'
    this.setAttribute('aria-pressed', String(show))
    this.setAttribute('aria-label', show ? '隐藏密码' : '显示密码')
  })
  form.addEventListener('submit', async event => {
    event.preventDefault()
    const action = form.querySelector('button[type=submit]')
    const error = byId('login-error')
    error.textContent = ''
    action.disabled = true
    action.textContent = '正在登录…'
    try {
      const response = await submit('login', new FormData(form))
      if (response.status === 204) {
        location.reload()
        return
      }
      error.textContent = response.status === 401 ? '请检查账号、密码和所属租户编号。' : '暂时无法登录，请稍后再试。'
    } catch {
      error.textContent = '连接失败，请检查网络后重试。'
    } finally {
      password.value = ''
    }
    action.disabled = false
    action.textContent = '登录'
  })
} else {
  document.title = '应用工作台 · Easy4j'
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
