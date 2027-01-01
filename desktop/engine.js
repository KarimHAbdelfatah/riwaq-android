'use strict'
// Starts the Suwayomi that the user installed, without its own window or browser page.
const { spawn } = require('node:child_process')
const fs = require('node:fs')
const path = require('node:path')

const files = (folder) => ({ java: path.join(folder, 'jre', 'bin', 'javaw.exe'), jar: path.join(folder, 'bin', 'Suwayomi-Server.jar') })

/** Folder of the installed Suwayomi, or null. */
function find(env = process.env) {
  const places = [env.ProgramFiles, env.ProgramW6432, env['ProgramFiles(x86)'], env.LOCALAPPDATA && path.join(env.LOCALAPPDATA, 'Programs')]
  return places.filter(Boolean).map((place) => path.join(place, 'Suwayomi-Server')).find((folder) => Object.values(files(folder)).every((f) => fs.existsSync(f))) ?? null
}

const isLocal = (url) => ['127.0.0.1', 'localhost', '[::1]'].includes(new URL(url).hostname)

/** It keeps running after Riwaq closes, because stopping it by force could damage its library. */
function start(folder, url, extra = {}) {
  const { java, jar } = files(folder)
  const settings = { ip: '127.0.0.1', port: new URL(url).port || 80, initialOpenInBrowserEnabled: false, ...extra }
  const args = Object.entries(settings).map(([key, value]) => `-Dsuwayomi.tachidesk.config.server.${key}=${value}`)
  return new Promise((resolve, reject) => {
    const child = spawn(java, [...args, '--add-exports=java.desktop/sun.awt=ALL-UNNAMED', '-jar', jar], { cwd: folder, detached: true, stdio: 'ignore', windowsHide: true })
    child.once('error', () => reject(new Error('Suwayomi could not be started.')))
    child.once('spawn', () => { child.unref(); resolve(child) })
  })
}

module.exports = { find, isLocal, start }
