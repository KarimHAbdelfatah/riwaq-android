'use strict'
const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const { Worker } = require('node:worker_threads')
const { cleanAddress, createClient, isPicture } = require('../suwayomi')
const fixtures = require('./fixtures.json')

test('cleans addresses', () => {
  assert.equal(cleanAddress(' localhost:4567/ '), 'http://localhost:4567')
  assert.equal(cleanAddress('https://home.example/manga/'), 'https://home.example/manga')
  for (const bad of ['', 'file:///c:/x', 'javascript:alert(1)', 'http://a:b@host']) assert.equal(cleanAddress(bad), null, bad)
})
test('only lets pictures through', () => {
  assert.ok(isPicture('/api/v1/manga/1/thumbnail?fetchedAt=12'))
  assert.ok(isPicture('/api/v1/manga/1/chapter/2/page/0'))
  assert.ok(isPicture('/api/v1/extension/icon/a.b.c_d'))
  for (const bad of ['/api/v1/extension/icon/../x', '/api/v1/extension/icon/..', '/api/v1/backup/export/file', '/api/v1/manga/1/../../x', '/api/graphql', '@evil/x']) assert.ok(!isPicture(bad), bad)
})
test('explains what went wrong', async () => {
  const client = (fetch) => createClient({ url: 'http://x', user: 'a', pass: 'b' }, fetch)
  const json = (body, status = 200) => async () => new Response(JSON.stringify(body), { status })
  await assert.rejects(client(async () => { throw new Error('ECONNREFUSED') }).library(), /Could not reach/)
  await assert.rejects(client(json({}, 401)).library(), /did not accept the login/)
  await assert.rejects(client(json({ errors: [{ message: 'Unauthorized' }] })).library(), /did not accept the login/)
  await assert.rejects(client(async () => new Response('<html>')).library(), /did not answer like/)
})
test('opens CBR files', async () => {
  const file = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'riwaq-')), 'a.cbr')
  fs.writeFileSync(file, Buffer.from(fixtures.rar, 'base64'))
  const pages = await new Promise((ok, no) => new Worker(path.join(__dirname, '../unrar-worker.js'), { workerData: file }).on('message', ok).on('error', no))
  assert.deepEqual(pages.map((p) => p.name), ['2.png', '10.png'])
  assert.equal(Buffer.from(pages[0].data).subarray(1, 4).toString(), 'PNG')
})
test('finds an installed Suwayomi', () => {
  const engine = require('../engine')
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'riwaq-')), folder = path.join(root, 'Suwayomi-Server')
  assert.equal(engine.find({ ProgramFiles: root }), null)
  for (const f of ['jre/bin/javaw.exe', 'bin/Suwayomi-Server.jar']) { fs.mkdirSync(path.dirname(path.join(folder, f)), { recursive: true }); fs.writeFileSync(path.join(folder, f), '') }
  assert.equal(engine.find({ ProgramFiles: root }), folder)
  assert.ok(engine.isLocal('http://127.0.0.1:4567') && !engine.isLocal('http://192.168.0.2:4567'))
})
