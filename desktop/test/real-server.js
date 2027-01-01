'use strict'
// Checks Riwaq's connection against a real Suwayomi server with one local manga in it.
const assert = require('node:assert/strict')
const { createClient } = require('../suwayomi')
const url = 'http://127.0.0.1:4567'
const ask = async (query) => { const r = await (await fetch(`${url}/api/graphql`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ query }) })).json(); if (r.errors) throw new Error(JSON.stringify(r.errors)); return r.data }
;(async () => {
  const client = createClient({ url }, fetch)
  let version
  for (let i = 0; !version; i++) try { version = await client.check() } catch (e) { if (i > 60) throw e; await new Promise((ok) => setTimeout(ok, 2000)) }
  const found = (await ask('mutation{fetchSourceManga(input:{source:"0",type:POPULAR,page:1}){mangas{id title}}}')).fetchSourceManga.mangas[0]
  await ask(`mutation{updateManga(input:{id:${found.id},patch:{inLibrary:true}}){manga{id}}}`)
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
