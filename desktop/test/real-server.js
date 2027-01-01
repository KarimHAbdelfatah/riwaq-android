'use strict'
// Starts the Suwayomi in the folder given, the way the app does, then checks it. Checks Riwaq's connection against a real Suwayomi server with one local manga in it.
const assert = require('node:assert/strict')
const { createClient } = require('../suwayomi')
const url = 'http://127.0.0.1:4567'
const engine = require('../engine')
const [folder, rootDir] = process.argv.slice(2)
;(async () => {
  await engine.start(folder, url, { rootDir })
  const client = createClient({ url }, fetch)
  let version
  for (let i = 0; !version; i++) try { version = await client.check() } catch (e) { if (i > 60) throw e; await new Promise((ok) => setTimeout(ok, 2000)) }
  const browse = await client.browse('0', 'POPULAR', 1)
  const search = await client.browse('0', 'SEARCH', 1, 'sample')
  const found = browse.manga[0]
  await client.setLibrary(found.id, true)
  assert.equal(search.manga[0].id, found.id)
  assert.deepEqual([await client.sources(), await client.extensions(), await client.fetchExtensions(), await client.repos()], [[], [], [], []])
  await assert.rejects(client.changeExtension('no.such.extension', 'install'), /Suwayomi/)
  await assert.rejects(client.addRepo('https://127.0.0.1:1/none.json'), /Suwayomi/)
  // An address that can not be loaded must not disappear silently
  const body = JSON.stringify({ query: 'mutation{setSettings(input:{settings:{extensionRepos:["https://127.0.0.1:1/index.json"]}}){settings{extensionRepos}}}' })
  console.log(await (await fetch(`${url}/api/graphql`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body })).text())
  await new Promise((ok) => setTimeout(ok, 3000))
  assert.deepEqual((await client.repos()).map((r) => r.failed), [true])
  await client.refresh(found.id)
  const [manga] = await client.library()
  const series = await client.series(manga.id)
  const pages = await client.pages(series.items[0].id)
  const picture = await client.picture(pages[0].replace('/server', ''))
  await client.save(series.items[0].id, true, 1)
  await client.markRead([series.items[1].id])
  const after = await client.series(manga.id)
  console.log('SUWAYOMI', version, JSON.stringify({ manga, series, pages, picture: [picture.status, picture.headers.get('content-type')], after: after.items[0] }))
  assert.equal(manga.name, 'Sample Story')
  assert.deepEqual(series.items.map((i) => i.number), [1, 2])
  assert.equal(pages.length, 2)
  assert.match(picture.headers.get('content-type'), /^image\//)
  assert.equal(after.items[0].done, true)
  assert.equal(after.items[1].done, true)
  process.exit(0)
})().catch((e) => { console.error(e); process.exit(1) })
