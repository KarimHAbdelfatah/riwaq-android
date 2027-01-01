'use strict'
const { app, BrowserWindow, Notification, dialog, ipcMain, net, protocol, safeStorage, session, shell } = require('electron')
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const { Readable } = require('node:stream')
const { Worker } = require('node:worker_threads')
const library = require('./library')
const suwayomi = require('./suwayomi')
const engine = require('./engine')

const CLIENT_ID = '62553' // AniList app whose redirect URL is riwaq://anilist-auth
const SMOKE = process.argv.includes('--smoke')
const ORIGIN = 'app://riwaq'
const KINDS = ['manga', 'anime']
const SAVED_KEYS = ['settings', 'links', 'progress', 'pending', 'alerts', 'recent']
const MIME = {
  html: 'text/html; charset=utf-8', css: 'text/css; charset=utf-8', js: 'text/javascript; charset=utf-8', mjs: 'text/javascript; charset=utf-8', wasm: 'application/wasm', woff2: 'font/woff2',
  png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', webp: 'image/webp', gif: 'image/gif', avif: 'image/avif',
  mp4: 'video/mp4', m4v: 'video/mp4', mov: 'video/mp4', webm: 'video/webm', mkv: 'video/x-matroska', cbz: 'application/zip', zip: 'application/zip',
}
// WebAssembly is for pictures inside PDF files
const CSP = "default-src 'self'; script-src 'self' 'wasm-unsafe-eval'; img-src 'self' https: blob: data:; media-src 'self'; style-src 'self' 'unsafe-inline'; connect-src 'self'; " +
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
  } else if (parts[0] === 'server') {
    return servePicture(url.pathname.slice('/server'.length) + url.search)
  } else if (parts[0] === 'pdfjs') {
    file = await library.resolveInside(path.dirname(require.resolve('pdfjs-dist/package.json')), parts.slice(1).join('/'))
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

/* Suwayomi */
function server(settings) {
  const s = settings ?? store.server
  if (!s) throw new Error('Connect to Suwayomi first.')
  let pass = s.pass
  if (!settings && pass) try { pass = safeStorage.decryptString(Buffer.from(pass, 'base64')) } catch { pass = '' }
  return suwayomi.createClient({ ...s, pass }, (url, options) => net.fetch(url, options))
}
/** Connects to Suwayomi, and starts it first when it is installed here but not running. */
let starting = null
const startServer = () => (starting ??= (async () => {
  const settings = store.server ?? { url: 'http://127.0.0.1:4567', user: '', pass: '' }
  const client = server(store.server ? undefined : settings)
  const attempt = () => client.check().then(() => true, (error) => { if (!error.unreachable) throw error; return false })
  let ready = await attempt()
  if (!ready) {
    if (!engine.isLocal(settings.url)) throw new Error('Could not reach Suwayomi. Check that it is running and that the address is right.')
    const folder = engine.find()
    if (!folder) throw new Error('NOT_INSTALLED')
    await engine.start(folder, settings.url)
    for (let i = 0; i < 75 && !ready; i++) { await new Promise((ok) => setTimeout(ok, 2000)); ready = await attempt() }
    if (!ready) throw new Error('Suwayomi is taking too long to start. Try again in a minute.')
  }
  if (!store.server) { store.server = settings; writeStore() }
  return { url: settings.url, user: settings.user }
})().finally(() => { starting = null }))
async function askServer(name, args) {
  try { return await server()[name](...args) } catch (error) {
    if (!error.unreachable || !engine.isLocal(store.server.url)) throw error
    await startServer()
    return server()[name](...args)
  }
}
async function servePicture(picturePath) {
  const response = store.server && await server().picture(picturePath)?.catch(() => null)
  const type = response?.headers.get('Content-Type') ?? ''
  if (!response?.ok || !/^image\/(?!svg)/i.test(type)) return new Response(null, { status: 404 })
  return new Response(response.body, { headers: { 'Content-Type': type, 'X-Content-Type-Options': 'nosniff', 'Cache-Control': 'private, max-age=3600' } })
}
/** Errors from a call reach the window as text, without the technical prefix that Electron adds. */
const answer = (action) => async (...args) => {
  try { return { data: await action(...args) } } catch (error) { return { error: error.message } }
}

/* CBR files and backups */
const unrar = (file) => new Promise((resolve, reject) => {
  const worker = new Worker(path.join(__dirname, 'unrar-worker.js'), { workerData: file })
  worker.once('message', resolve)
  worker.once('error', reject)
  worker.once('exit', () => reject(new Error('This file could not be opened.')))
})
const BACKUP_KEYS = ['settings', 'links', 'progress']
const BACKUP_TYPE = [{ name: 'Riwaq backup', extensions: ['json'] }]
async function exportBackup() {
  const { canceled, filePath } = await dialog.showSaveDialog(window, { defaultPath: `riwaq-backup-${new Date().toISOString().slice(0, 10)}.json`, filters: BACKUP_TYPE })
  if (canceled) return false
  const { me, ...settings } = store.settings ?? {}
  await fs.promises.writeFile(filePath, JSON.stringify({ app: 'riwaq', backup: 1, settings, links: store.links ?? {}, progress: store.progress ?? {} }))
  return true
}
async function importBackup() {
  const { canceled, filePaths } = await dialog.showOpenDialog(window, { properties: ['openFile'], filters: BACKUP_TYPE })
  if (canceled) return false
  const backup = JSON.parse(await fs.promises.readFile(filePaths[0], 'utf8').catch(() => 'null').then((text) => text.trim() || 'null'))
  const plain = (v) => v && typeof v === 'object' && !Array.isArray(v)
  if (backup?.app !== 'riwaq' || backup.backup !== 1 || !BACKUP_KEYS.every((key) => plain(backup[key]))) throw new Error('This is not a Riwaq backup.')
  const me = store.settings?.me
  for (const key of BACKUP_KEYS) store[key] = backup[key]
  if (me) store.settings.me = me
  writeStore()
  return true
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
  server: store.server ? { url: store.server.url, user: store.server.user } : null,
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
handle('unrar', answer(async (key) => {
  const file = store.folders?.manga && await library.resolveInside(store.folders.manga, String(key))
  if (!file || !/\.(cbr|rar|cbz|zip)$/i.test(file)) throw new Error('This file could not be opened.')
  return unrar(file)
}))
handle('exportBackup', answer(exportBackup))
handle('importBackup', answer(() => importBackup().catch((error) => { throw error instanceof SyntaxError ? new Error('This is not a Riwaq backup.') : error })))
handle('connect', answer(async (address, user, pass) => {
  const url = suwayomi.cleanAddress(address)
  if (!url) throw new Error('This is not a valid address.')
  const version = await server({ url, user: String(user ?? ''), pass: String(pass ?? '') }).check()
  store.server = { url, user: String(user ?? ''), pass: pass ? safeStorage.encryptString(String(pass)).toString('base64') : '' }
  writeStore()
  return { url, user: store.server.user, version }
}))
handle('disconnect', () => { delete store.server; writeStore() })
handle('startServer', answer(startServer))
for (const name of ['library', 'series', 'refresh', 'pages', 'save', 'markRead', 'setLibrary', 'sources', 'browse', 'extensions', 'fetchExtensions', 'changeExtension', 'repos', 'addRepo', 'removeRepo']) {
  handle(`server:${name}`, answer((...args) => askServer(name, args)))
}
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
    if (SMOKE) return app.exit(await require('./smoke')(window, store) ? 0 : 1)
  } catch (error) {
    console.error(error)
    if (SMOKE) return app.exit(1)
  }
  startUpdates()
  if (store.server && engine.isLocal(store.server.url)) startServer().catch((error) => console.warn(error.message))
  checkAlerts()
  setInterval(checkAlerts, 2 * 3600_000)
})
