'use strict'
// Finds manga chapters and anime episodes in the folders the user chose.
const fs = require('node:fs/promises')
const path = require('node:path')

const TYPES = {
  manga: /\.(cbz|zip|cbr|rar|pdf)$/i,
  anime: /\.(mkv|mp4|webm|m4v|mov)$/i,
}
const IMAGE = /\.(jpe?g|png|webp|gif|avif)$/i
const SUBTITLE = /\.(srt|vtt|ass|ssa)$/i
const collator = new Intl.Collator(undefined, { numeric: true, sensitivity: 'base' })

const QUALITY = /\b(\d{3,4}p|[xh]\.?26[45]|10.?bit|8.?bit|web.?dl|web.?rip|blu.?ray|bd|hevc|aac)\b/gi
const PATTERNS = {
  manga: [
    /(?:^|[\s\-#])(?:chapter|chap|ch|c|#)\.?\s*(\d+(?:\.\d+)?)(?![a-z])/i,
    /\s-\s*(\d+(?:\.\d+)?)\b/,
    /(?:^|\s)#?(\d+(?:\.\d+)?)$/,
  ],
  anime: [
    /\bs\d{1,2}\s*e(\d{1,4})\b/i,
    /\b(?:episode|ep|e)\s*(\d{1,4})\b/i,
    /\s-\s*(\d{1,4})(?:v\d)?\b/,
    /(?:^|\s)(\d{1,4})(?:v\d)?$/,
    /^(\d{1,4})\b/,
  ],
}
const VOLUME = /(?:^|[\s\-])(?:volume|vol|v)\.?\s*(\d+)(?![a-z])/i

/** Title and number read from a file name such as "[Group] Title - 05 (1080p).mkv". */
function parseName(kind, file) {
  const base = file.replace(/\.[a-z0-9]{2,4}$/i, '')
  let name = base.replace(/\([^)]*\)|\[[^\]]*]/g, ' ')
  if (kind === 'anime') name = name.replace(QUALITY, ' ').replace(/\./g, ' ')
  name = name.replace(/_/g, ' ').replace(/\s+/g, ' ').trim()
  const volume = kind === 'manga' ? name.match(VOLUME) : null
  let match = null
  for (const pattern of PATTERNS[kind]) if ((match = name.match(pattern))) break
  // "Title v03" is volume 3, not chapter 3
  if (volume && match && match.index >= volume.index && /^[\s\-]*v/i.test(name.slice(volume.index)) && !/c|#/i.test(match[0])) match = null
  const cut = Math.min(match?.index ?? name.length, volume?.index ?? name.length)
  const title = name.slice(0, cut).replace(/[\s\-,:#]+$/, '').trim() || base
  return { title, number: match ? Number(match[1]) : null, volume: volume ? Number(volume[1]) : null }
}

async function list(dir) {
  try {
    return (await fs.readdir(dir, { withFileTypes: true })).filter((e) => !e.name.startsWith('.') && e.name !== '__MACOSX')
  } catch {
    return []
  }
}

/** One folder is one series. Loose files are grouped by the title in their name. */
async function scan(kind, root) {
  const series = new Map()
  const add = (name, item) => series.set(name, [...(series.get(name) ?? []), item])

  const visit = async (dir, seriesName, depth) => {
    const entries = await list(path.join(root, dir))
    const subtitles = entries.filter((e) => e.isFile() && SUBTITLE.test(e.name))
    const images = entries.filter((e) => e.isFile() && IMAGE.test(e.name)).map((e) => e.name).sort(collator.compare)
    for (const entry of entries) {
      const relative = path.posix.join(dir.split(path.sep).join('/'), entry.name)
      if (entry.isFile() && TYPES[kind].test(entry.name)) {
        const info = parseName(kind, entry.name)
        const stem = entry.name.replace(/\.[^.]+$/, '')
        add(seriesName ?? info.title, {
          key: relative,
          name: label(kind, info, stem),
          number: info.number,
          type: kind === 'anime' ? 'video' : /\.pdf$/i.test(entry.name) ? 'pdf' : /r$/i.test(entry.name) ? 'rar' : 'zip',
          subtitles: subtitles.filter((s) => s.name.startsWith(stem)).map((s) => path.posix.join(path.posix.dirname(relative), s.name)),
        })
      } else if (entry.isDirectory() && depth < 3) {
        await visit(relative, kind === 'anime' && seriesName ? `${seriesName} ${entry.name}` : seriesName ?? entry.name, depth + 1)
      }
    }
    if (kind === 'manga' && images.length && dir) {
      const info = parseName(kind, path.posix.basename(dir))
      // A folder of pictures directly in the library is a series with a single chapter
      const nested = dir.includes('/')
      add(seriesName, {
        key: dir,
        name: nested ? label(kind, info, path.posix.basename(dir)) : seriesName,
        number: nested ? info.number : null,
        type: 'images',
        pages: images.map((n) => path.posix.join(dir, n)),
        subtitles: [],
      })
    }
  }
  await visit('', null, 0)

  return [...series]
    .map(([name, items]) => ({
      name,
      items: items.sort((a, b) => (a.number ?? Infinity) - (b.number ?? Infinity) || collator.compare(a.key, b.key)),
    }))
    .sort((a, b) => collator.compare(a.name, b.name))
}

function label(kind, info, stem) {
  if (info.number != null) return `${kind === 'anime' ? 'Episode' : 'Chapter'} ${info.number}`
  return info.volume != null ? `Volume ${info.volume}` : stem
}

/** Full path of a file in the library, or null if the path leaves the folder. */
async function resolveInside(root, relative) {
  try {
    const base = await fs.realpath(root)
    const full = await fs.realpath(path.join(base, relative))
    return full === base || full.startsWith(base + path.sep) ? full : null
  } catch {
    return null
  }
}

/** Start and end of a "Range: bytes=" header, or null if there is none that fits. */
function parseRange(header, size) {
  const match = /^bytes=(\d*)-(\d*)$/.exec(header ?? '')
  if (!match || (!match[1] && !match[2])) return null
  let start = match[1] ? Number(match[1]) : Math.max(0, size - Number(match[2]))
  const end = match[1] && match[2] ? Math.min(Number(match[2]), size - 1) : size - 1
  return start <= end ? { start, end } : null
}

module.exports = { parseName, scan, resolveInside, parseRange }
