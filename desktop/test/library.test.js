'use strict'
const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const { parseName, scan, resolveInside, parseRange } = require('../library')

test('reads titles and numbers', () => {
  const a = (f) => { const { title, number } = parseName('anime', f); return [title, number] }
  const m = (f) => { const { title, number, volume } = parseName('manga', f); return [title, number, volume] }
  assert.deepEqual(a('[Group] Sample Show - 05 (1080p) [ABCD1234].mkv'), ['Sample Show', 5])
  assert.deepEqual(a('Sample.Show.S02E11.1080p.WEB-DL.x264.mkv'), ['Sample Show', 11])
  assert.deepEqual(a('Sample Movie (2020).mkv'), ['Sample Movie', null])
  assert.deepEqual(m('Sample_Story 1 - c004 (v01) [Grp].cbz'), ['Sample Story 1', 4, null])
  assert.deepEqual(m('Sample Story Ch. 12.5.cbz'), ['Sample Story', 12.5, null])
  assert.deepEqual(m('Sample Story v03.cbz'), ['Sample Story', null, 3])
  assert.deepEqual(m('Sample Story 012.cbz'), ['Sample Story', 12, null])
})
test('groups files and stays inside the folder', async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'riwaq-'))
  const put = (f) => { fs.mkdirSync(path.dirname(path.join(root, f)), { recursive: true }); fs.writeFileSync(path.join(root, f), 'x') }
  ;['Show/Show - 10.mkv', 'Show/Show - 2.mkv', 'Show/Show - 2.en.srt', 'Show/Season 2/Show - 1.mp4', 'Loose - 01.mp4', 'Show/note.txt'].forEach(put)
  const anime = await scan('anime', root)
  assert.deepEqual(anime.map((s) => [s.name, s.items.map((i) => i.number)]), [['Loose', [1]], ['Show', [2, 10]], ['Show Season 2', [1]]])
  assert.deepEqual(anime[1].items[0].subtitles, ['Show/Show - 2.en.srt'])
  ;['Story/Chapter 2/10.jpg', 'Story/Chapter 2/2.jpg', 'Story/Story 1.cbz', 'Story/Story 3.cbr', 'Story/Story 4.pdf'].forEach(put)
  const manga = await scan('manga', root)
  assert.deepEqual(manga.map((s) => [s.name, s.items.map((i) => [i.number, i.type])]), [['Story', [[1, 'zip'], [2, 'images'], [3, 'rar'], [4, 'pdf']]]])
  assert.deepEqual(manga[0].items[1].pages, ['Story/Chapter 2/2.jpg', 'Story/Chapter 2/10.jpg'])
  assert.equal(await resolveInside(root, '../'), null)
  assert.ok(await resolveInside(root, 'Show/note.txt'))
})
test('reads ranges', () => {
  assert.deepEqual(parseRange('bytes=2-4', 10), { start: 2, end: 4 })
  assert.deepEqual(parseRange('bytes=5-', 10), { start: 5, end: 9 })
  assert.deepEqual(parseRange('bytes=-3', 10), { start: 7, end: 9 })
  assert.equal(parseRange('bytes=20-', 10), null)
  assert.equal(parseRange(null, 10), null)
})
