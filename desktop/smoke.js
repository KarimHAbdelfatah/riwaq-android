'use strict'
// Started with --smoke after a build: opens the finished app with sample files and checks it.
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')

module.exports = async (window, store) => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'riwaq-files-'))
  const fixtures = JSON.parse(fs.readFileSync(process.env.RIWAQ_FIXTURES, 'utf8'))
  const put = (name, data) => { fs.mkdirSync(path.dirname(path.join(root, name)), { recursive: true }); fs.writeFileSync(path.join(root, name), data) }
  put('anime/Sample Show/Sample Show - 02.mp4', '0123456789')
  put('manga/Sample Story/Sample Story 1.cbr', Buffer.from(fixtures.rar, 'base64'))
  put('manga/Sample Story/Sample Story 2.pdf', Buffer.from(fixtures.pdf, 'base64'))
  store.folders = { anime: path.join(root, 'anime'), manga: path.join(root, 'manga') }
  const result = await window.webContents.executeJavaScript(`(async () => {
    const wait = (test, what) => new Promise((ok, no) => { const end = Date.now() + 20000; const look = () => { const v = test(); v ? ok(v) : Date.now() > end ? no(new Error('timeout: ' + what)) : setTimeout(look, 100) }; look() })
    const $ = (s) => document.querySelector(s)
    await wait(() => document.querySelectorAll('#nav a').length > 5, 'nav')
    const series = await riwaq.scan('anime')
    const part = await fetch('/files/anime/' + series[0].items[0].key.split('/').map(encodeURIComponent).join('/'), { headers: { Range: 'bytes=2-4' } })
    const outside = await fetch('/files/anime/..%2f..%2fanything')
    location.hash = 'manga/Sample%20Story'
    const open = async (n) => { (await wait(() => $('[data-n="' + n + '"]'), 'list')).click(); const im = await wait(() => { const i = $('#pages img'); return i && i.naturalWidth && i }, 'page ' + n); const size = im.naturalWidth + 'x' + im.naturalHeight + ' ' + $('#pn').textContent; $('#x').click(); return size }
    const cbr = await open(0), pdf = await open(1)
    const server = await riwaq.connect('127.0.0.1:1', '', ''), missing = await riwaq.startServer(), blocked = await fetch('/server/api/graphql')
    return { series: series[0].name, number: series[0].items[0].number, status: part.status, part: await part.text(), outside: outside.status, cbr, pdf, server: server.error, missing: missing.error, blocked: blocked.status, node: typeof require, font: (await document.fonts.load('16px Archivo')).length }
  })()`)
  console.log('SMOKE', JSON.stringify(result))
  return result.series === 'Sample Show' && result.number === 2 && result.status === 206 && result.part === '234' && result.outside === 404 &&
    result.cbr === '40x60 1 / 2' && result.pdf.endsWith('1 / 2') && /Could not reach/.test(result.server) && result.missing === 'NOT_INSTALLED' && result.blocked === 404 && result.node === 'undefined' && result.font === 1
}
