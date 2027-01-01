'use strict'
const { app, BrowserWindow, Notification, dialog, ipcMain, net, protocol, safeStorage, session, shell } = require('electron')
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const { Readable } = require('node:stream')
const library = require('./library')

const CLIENT_ID = '62553' // AniList app whose redirect URL is riwaq://anilist-auth
const SMOKE = process.argv.includes('--smoke')
const ORIGIN = 'app://riwaq'
const KINDS = ['manga', 'anime']
const SAVED_KEYS = ['settings', 'links', 'progress', 'pending', 'alerts']
const MIME = {
  html: 'text/html; charset=utf-8', css: 'text/css; charset=utf-8', js: 'text/javascript; charset=utf-8', woff2: 'font/woff2',
  png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', webp: 'image/webp', gif: 'image/gif', avif: 'image/avif',
  mp4: 'video/mp4', m4v: 'video/mp4', mov: 'video/mp4', webm: 'video/webm', mkv: 'video/x-matroska', cbz: 'application/zip', zip: 'application/zip',
}
const CSP = "default-src 'self'; img-src 'self' https: blob: data:; media-src 'self'; style-src 'self' 'unsafe-inline'; connect-src 'self'; " +
  'frame-src https://www.youtube.com; object-src \'none\'; base-uri \'none\'; form-action \'none\''

if (SMOKE) app.setPath('userData', fs.mkdtempSync(path.join(os.tmpdir(), 'riwaq-smoke-')))
protocol.registerSchemesAsPrivileged([{ scheme: 'app', privileges: { standard: true, secure: true, supportFetchAPI: true, stream: true } }])
if (!SMOKE && !app.requestSingleInstanceLock()) app.quit()

let window
let store = {}
const storePath = () => path.join(app.getPath('userData'), 'riwaq.json')

function readStore() {
  try { store = JSON.parse(fs.readFileSync(storePath(), 'utf8')) } catch { store = {} }
}
function writeStore() {
  const temporary = storePath() + '.new'
  fs.writeFileSync(temporary, JSON.stringify(store))
  fs.renameSync(temporary, storePath())
}

/* AniList */
function token() {
  if (!store.token) return null
  try { return safeStorage.decryptString(Buffer.from(store.token, 'base64')) } catch { return null }
}
async function gql(query, variables) {
  const headers = { 'Content-Type': 'application/json', Accept: 'application/json' }
  const key = token()
  if (key) headers.Authorization = `Bearer ${key}`
  let response
  try {
    response = await net.fetch('https://graphql.anilist.co', { method: 'POST', headers, body: JSON.stringify({ query, variables }) })
  } catch {
    return { error: 'Could not reach AniList. Check your connection.', offline: true }
  }
  if (response.status === 429) return { error: `AniList is limiting requests. Try again in ${Number(response.headers.get('Retry-After')) || 60} seconds.`, offline: true }
  if (response.status >= 500) return { error: 'AniList is having problems right now. Try again later.', offline: true }
  const body = await response.json().catch(() => null)
  if (!body) return { error: 'AniList did not answer correctly. Try again later.', offline: true }
  if (body.errors) {
    const message = body.errors[0]?.message || 'AniList returned an error.'
    if (key && /invalid token|unauthorized/i.test(message)) {
      delete store.token
      writeStore()
      window?.webContents.send('login', { loggedIn: false })
      return { error: 'Your AniList login expired. Log in again.' }
    }
    return { error: message }
  }
  return { data: body.data }
}

let loginStarted = 0
function handleLink(link) {
  let url
  try { url = new URL(link) } catch { return }
  if (url.protocol !== 'riwaq:' || url.host !== 'anilist-auth') return
  const key = new URLSearchParams(url.hash.slice(1)).get('access_token')
  // Only accept a login that was started here
  if (!key || Date.now() - loginStarted > 15 * 60_000) return
  loginStarted = 0
  store.token = safeStorage.encryptString(key).toString('base64')
  writeStore()
  window?.webContents.send('login', { loggedIn: true })
  focusWindow()
}
function focusWindow() {
  if (!window) return
  if (window.isMinimized()) window.restore()
  window.show()
  window.focus()
}

/* Files: app://riwaq/... is the app, app://riwaq/files/manga/... is the user's library */
async function serve(request) {
  const url = new URL(request.url)
  if (url.host !== 'riwaq') return new Response(null, { status: 404 })
  const parts = decodeURIComponent(url.pathname).split('/').filter(Boolean)
  let file = null
  if (parts[0] === 'files' && KINDS.includes(parts[1])) {
    const root = store.folders?.[parts[1]]
    if (root) file = await library.resolveInside(root, parts.slice(2).join('/'))
  } else if (url.pathname === '/jszip.js') {
    file = require.resolve('jszip/dist/jszip.min.js')
  } else if (url.pathname === '/archivo.woff2') {
    file = path.join(__dirname, 'node_modules/@fontsource-variable/archivo/files/archivo-latin-wght-normal.woff2')
  } else {
    file = await library.resolveInside(path.join(__dirname, 'renderer'), parts.join('/') || 'index.html')
  }
  const stat = file && await fs.promises.stat(file).catch(() => null)
  if (!stat?.isFile()) return new Response(null, { status: 404 })

  const headers = {
    'Content-Type': MIME[path.extname(file).slice(1).toLowerCase()] ?? 'text/plain; charset=utf-8',
    'Content-Security-Policy': CSP,
    'X-Content-Type-Options': 'nosniff',
    'Accept-Ranges': 'bytes',
  }
  const range = library.parseRange(request.headers.get('Range'), stat.size)
  headers['Content-Length'] = String(range ? range.end - range.start + 1 : stat.size)
  if (range) headers['Content-Range'] = `bytes ${range.start}-${range.end}/${stat.size}`
  const body = stat.size ? Readable.toWeb(fs.createReadStream(file, range ?? {})) : null
  return new Response(body, { status: range ? 206 : 200, headers })
}

const openUrl = (url) => { if (/^https?:\/\//i.test(String(url))) return shell.openExternal(String(url)) }

/* New episodes and chapters */
const ALERTS = `query($id:Int){manga:MediaListCollection(userId:$id,type:MANGA,status_in:[CURRENT,REPEATING]){lists{entries{...E}}}
anime:MediaListCollection(userId:$id,type:ANIME,status_in:[CURRENT,REPEATING]){lists{entries{...E}}}}
fragment E on MediaList{progress media{id type status chapters episodes title{userPreferred} nextAiringEpisode{episode}}}`
async function checkAlerts() {
  if (!token() || !store.userId) return
  const { data } = await gql(ALERTS, { id: store.userId })
  if (!data) return
  const known = store.alerts ?? {}
  const next = {}
  const entries = [data.manga, data.anime].flatMap((c) => c?.lists ?? []).flatMap((l) => l?.entries ?? [])
  for (const { media, progress } of entries) {
    const anime = media.type === 'ANIME'
    const count = (!anime ? media.chapters : media.nextAiringEpisode ? media.nextAiringEpisode.episode - 1 : media.status === 'FINISHED' ? media.episodes : null) ?? known[media.id] ?? 0
    next[media.id] = count
    if (known[media.id] == null || count <= known[media.id] || count <= (progress ?? 0)) continue
    const notification = new Notification({ title: media.title.userPreferred, body: anime ? `Episode ${count} is out` : `Now listed with ${count} chapters` })
    notification.on('click', () => { focusWindow(); window?.webContents.send('openMedia', media.id) })
    notification.show()
  }
  store.alerts = next
  writeStore()
}

/* Calls from the window */
const handle = (channel, action) => ipcMain.handle(channel, (event, ...args) => {
  if (!event.senderFrame?.url.startsWith(ORIGIN + '/')) throw new Error('Not allowed')
  return action(...args)
})
handle('load', () => ({
  ...Object.fromEntries(SAVED_KEYS.map((key) => [key, store[key] ?? {}])),
  folders: store.folders ?? {}, loggedIn: !!token(), version: app.getVersion(),
}))
handle('save', (key, value) => {
  if (!SAVED_KEYS.includes(key) || typeof value !== 'object') return
  store[key] = value
  writeStore()
})
handle('gql', async (query, variables) => {
  const result = await gql(String(query), variables)
  const viewer = result.data?.Viewer?.id
  if (viewer && viewer !== store.userId) { store.userId = viewer; store.alerts = {}; writeStore(); checkAlerts() }
  return result
})
handle('login', () => {
  loginStarted = Date.now()
  return openUrl(`https://anilist.co/api/v2/oauth/authorize?client_id=${CLIENT_ID}&response_type=token`)
})
handle('logout', () => { delete store.token; delete store.userId; store.alerts = {}; writeStore() })
handle('pickFolder', async (kind) => {
  if (!KINDS.includes(kind)) return null
  const result = await dialog.showOpenDialog(window, { properties: ['openDirectory'] })
  if (result.canceled) return store.folders?.[kind] ?? null
  store.folders = { ...store.folders, [kind]: result.filePaths[0] }
  writeStore()
  return result.filePaths[0]
})
handle('scan', (kind) => (KINDS.includes(kind) && store.folders?.[kind] ? library.scan(kind, store.folders[kind]) : []))
handle('openFile', async (key) => {
  const file = store.folders?.anime && await library.resolveInside(store.folders.anime, String(key))
  if (file && /\.(mkv|mp4|webm|m4v|mov)$/i.test(file)) await shell.openPath(file)
})
handle('openUrl', (url) => openUrl(url))
handle('fullscreen', (on) => window.setFullScreen(!!on))
handle('installUpdate', () => require('electron-updater').autoUpdater.quitAndInstall())

function startUpdates() {
  if (!app.isPackaged) return
  const { autoUpdater } = require('electron-updater')
  autoUpdater.on('update-downloaded', (info) => window?.webContents.send('update', info.version))
  autoUpdater.on('error', (error) => console.error('Update check failed', error?.message))
  const check = () => autoUpdater.checkForUpdates().catch(() => {})
  check()
  setInterval(check, 3 * 3600_000)
}

function createWindow() {
  window = new BrowserWindow({
    width: 1280, height: 820, minWidth: 820, minHeight: 560, show: false, autoHideMenuBar: true, backgroundColor: '#131214', title: 'Riwaq',
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, sandbox: true, nodeIntegration: false },
  })
  window.removeMenu()
  window.once('ready-to-show', () => { if (!SMOKE) window.show() })
  window.on('closed', () => { window = null })
  window.webContents.setWindowOpenHandler(({ url }) => { openUrl(url); return { action: 'deny' } })
  window.webContents.on('will-navigate', (event, url) => { if (!url.startsWith(ORIGIN + '/')) { event.preventDefault(); openUrl(url) } })
  return window.loadURL(ORIGIN + '/')
}

async function smoke() {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'riwaq-files-'))
  fs.mkdirSync(path.join(root, 'Sample Show'))
  fs.writeFileSync(path.join(root, 'Sample Show', 'Sample Show - 02.mp4'), '0123456789')
  store.folders = { anime: root }
  const result = await window.webContents.executeJavaScript(`(async () => {
    const wait = (test) => new Promise((ok, no) => { const end = Date.now() + 15000; const look = () => test() ? ok() : Date.now() > end ? no(new Error('timeout')) : setTimeout(look, 100); look() })
    await wait(() => document.querySelectorAll('#nav a').length > 5)
    const series = await riwaq.scan('anime')
    const part = await fetch('/files/anime/' + series[0].items[0].key.split('/').map(encodeURIComponent).join('/'), { headers: { Range: 'bytes=2-4' } })
    const outside = await fetch('/files/anime/..%2f..%2fanything')
    return { series: series[0].name, number: series[0].items[0].number, status: part.status, part: await part.text(), outside: outside.status, zip: typeof JSZip, node: typeof require, font: (await document.fonts.load('16px Archivo')).length }
  })()`)
  console.log('SMOKE', JSON.stringify(result))
  const good = result.series === 'Sample Show' && result.number === 2 && result.status === 206 && result.part === '234' && result.outside === 404 &&
    result.zip === 'function' && result.node === 'undefined' && result.font === 1
  app.exit(good ? 0 : 1)
}

app.on('second-instance', (_event, argv) => {
  focusWindow()
  const link = argv.find((a) => a.startsWith('riwaq://'))
  if (link) handleLink(link)
})
app.on('open-url', (event, link) => { event.preventDefault(); handleLink(link) })
app.on('window-all-closed', () => app.quit())

app.whenReady().then(async () => {
  app.setAppUserModelId('app.riwaq.desktop')
  if (app.isPackaged) app.setAsDefaultProtocolClient('riwaq')
  readStore()
  protocol.handle('app', serve)
  session.defaultSession.setPermissionRequestHandler((_contents, permission, done) => done(permission === 'fullscreen'))
  // YouTube only plays in pages that say where they are
  session.defaultSession.webRequest.onBeforeSendHeaders({ urls: ['https://www.youtube.com/embed/*'] }, (details, done) => {
    done({ requestHeaders: { ...details.requestHeaders, Referer: 'https://riwaq.karim-habdelfatah.workers.dev/' } })
  })
  try {
    await createWindow()
    if (SMOKE) return await smoke()
  } catch (error) {
    console.error(error)
    if (SMOKE) return app.exit(1)
  }
  startUpdates()
  checkAlerts()
  setInterval(checkAlerts, 2 * 3600_000)
})
