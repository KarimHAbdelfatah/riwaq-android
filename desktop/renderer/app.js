'use strict'
{
const $ = (s, root = document) => root.querySelector(s), view = $('#view'), stage = $('#stage'), dlg = $('#dlg')
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]))
const https = (u) => (/^https?:\/\//i.test(u ?? '') ? u : '')
const collator = new Intl.Collator(undefined, { numeric: true })
let saved = {}, me = null, anime = false
const keep = (key) => riwaq.save(key, saved[key])

let toastTimer
function toast(message, label, action) {
  clearTimeout(toastTimer)
  $('#toast').innerHTML = `<div><span>${esc(message)}</span>${label ? `<button>${esc(label)}</button>` : ''}</div>`
  if (label) $('#toast button').onclick = () => { $('#toast').innerHTML = ''; action() }
  else toastTimer = setTimeout(() => { $('#toast').innerHTML = '' }, 4500)
}

/* ---------- AniList ---------- */
const M = 'id type title{userPreferred} coverImage{large} bannerImage chapters episodes averageScore status format nextAiringEpisode{episode}'
const E = 'id status progress score(format:POINT_100) updatedAt', NAMES = 'names:title{romaji english native} synonyms'
class Offline extends Error {}
async function gql(query, variables = {}) {
  const r = await riwaq.gql(query, variables)
  if (r.error) throw r.offline ? new Offline(r.error) : new Error(r.error)
  return r.data
}
const isAnime = (m) => m.type === 'ANIME', total = (m) => (isAnime(m) ? m.episodes : m.chapters), type = () => (anime ? 'ANIME' : 'MANGA')
const STATUS = (a) => ({ CURRENT: a ? 'Watching' : 'Reading', PLANNING: a ? 'Plan to watch' : 'Plan to read', COMPLETED: 'Completed', PAUSED: 'On hold', DROPPED: 'Dropped', REPEATING: a ? 'Rewatching' : 'Rereading' })
/** Episodes of a running show that are out but not watched yet. */
const missed = (e) => (isAnime(e.media) && ['CURRENT', 'REPEATING'].includes(e.status) && e.media.nextAiringEpisode ? Math.max(0, e.media.nextAiringEpisode.episode - 1 - e.progress) : 0)
const missedRail = (list) => rail('Missed episodes', list.filter((e) => missed(e)).map((e) => card(e.media, missed(e) === 1 ? `Episode ${e.progress + 1} is waiting` : `${missed(e)} episodes waiting`)).join(''))
const lists = {}, listTimes = {}
async function getList(kind = type(), fresh) {
  // The phone may have changed it in the meantime
  if (!lists[kind] || fresh || Date.now() - listTimes[kind] > 30_000) {
    const d = await gql(`query($id:Int,$t:MediaType){MediaListCollection(userId:$id,type:$t){lists{entries{${E} media{${M}}}}}}`, { id: me.id, t: kind })
    const seen = new Map()
    for (const l of d.MediaListCollection.lists) for (const e of l.entries) seen.set(e.media.id, e)
    listTimes[kind] = Date.now()
    lists[kind] = [...seen.values()].sort((a, b) => b.updatedAt - a.updatedAt)
  }
  return lists[kind]
}
async function saveEntry(mediaId, v) {
  const d = await gql(`mutation($mediaId:Int,$status:MediaListStatus,$progress:Int,$scoreRaw:Int){SaveMediaListEntry(mediaId:$mediaId,status:$status,progress:$progress,scoreRaw:$scoreRaw){${E}}}`, { mediaId, ...v })
  delete lists.ANIME; delete lists.MANGA
  return d.SaveMediaListEntry
}
/** Finished files only ever move AniList forward. */
async function advance(mediaId, number) {
  const m = (await gql(`query($id:Int){Media(id:$id){type chapters episodes mediaListEntry{${E}}}}`, { id: mediaId })).Media, cur = m.mediaListEntry
  if (cur && (cur.status === 'COMPLETED' || cur.progress >= number)) return false
  await saveEntry(mediaId, { progress: number, status: total(m) && number >= total(m) ? 'COMPLETED' : cur?.status === 'REPEATING' ? 'REPEATING' : 'CURRENT' })
  return true
}
let sending = false
async function sendPending() {
  if (!me || sending) return
  sending = true
  for (const [id, number] of Object.entries(saved.pending)) {
    try {
      if (await advance(+id, number)) toast(`AniList updated to ${number}`)
      if (saved.pending[id] === number) delete saved.pending[id]
    } catch (e) {
      if (!(e instanceof Offline)) { delete saved.pending[id]; toast(e.message) } else { toast('Saved. AniList will update when you are back online.'); break }
    }
  }
  keep('pending'); sending = false
}
addEventListener('online', sendPending)

/* ---------- library on this computer ---------- */
const scans = {}
const scan = async (kind, fresh) => (scans[kind] && !fresh ? scans[kind] : (scans[kind] = (await riwaq.scan(kind)).map((s) => ({ ...s, kind }))))
const fileUrl = (kind, key) => `/files/${kind}/` + key.split('/').map(encodeURIComponent).join('/')
const mark = (kind, key) => saved.progress[`${kind}:${key}`] ?? {}
const setMark = (kind, key, v) => { saved.progress[`${kind}:${key}`] = v; keep('progress') }
/* Progress of one file, or of one chapter on the Suwayomi server */
const ownMark = (series, item) => (series.kind === 'server' ? item : mark(series.kind, item.key))
/** Chapters that AniList already counts are done too, wherever they were read. */
const onAniList = (series, item) => !ownMark(series, item).done && item.number != null && item.number <= (series.reached ?? 0)
const getMark = (series, item) => (onAniList(series, item) ? { done: true, label: 'Read on AniList' } : ownMark(series, item))
/** How far AniList says the user is, including progress that is still waiting to be sent. */
async function findReached(series) {
  const id = saved.links[`${series.kind}:${series.name}`]?.id
  if (!me || !id) return 0
  const entry = await getList(mediaType(series.kind)).then((list) => list.find((e) => e.media.id === id), () => null)
  return Math.max(entry?.status === 'COMPLETED' ? Infinity : entry?.progress ?? 0, saved.pending[id] ?? 0)
}
/** The next one with another number, because the same chapter can be there from several groups. */
const following = (series, item) => series.items.slice(series.items.indexOf(item) + 1).find((i) => i.number == null || i.number !== item.number)
const seriesHash = (kind, name, id) => (kind === 'server' ? `server/${id}` : `${kind === 'anime' ? 'videos' : 'manga'}/${encodeURIComponent(name)}`)
function remember(series, item) {
  const key = `${series.kind}:${series.name}`
  saved.recent[key] = { kind: series.kind, name: series.name, id: series.id ?? null, cover: saved.links[key]?.cover || series.cover || '', title: saved.links[key]?.title ?? series.name, item: item.name, time: Date.now() }
  const old = Object.entries(saved.recent).sort((a, b) => b[1].time - a[1].time).slice(20)
  for (const [k] of old) delete saved.recent[k]
  keep('recent')
}
/** Opens a series and starts its next chapter or episode. */
let startNext = false
function resume(hash) { startNext = true; if (location.hash === '#' + hash) route(); else location.hash = hash }
const unsaved = new Map()
let savingTimer
async function saveToServer() {
  clearTimeout(savingTimer)
  const all = [...unsaved.values()]; unsaved.clear()
  for (const item of all) { const r = await riwaq.server.save(item.id, item.done, item.at ?? 0); if (r.error) { toast(r.error); break } }
}
function putMark(series, item, v) {
  if (series.kind !== 'server') return setMark(series.kind, item.key, v)
  Object.assign(item, { at: v.at ?? 0, done: !!v.done, label: v.label })
  unsaved.set(item.id, item); clearTimeout(savingTimer); savingTimer = setTimeout(saveToServer, 1000)
}
function finished(series, item) {
  const kind = series.kind
  putMark(series, item, { done: true })
  const link = saved.links[`${kind}:${series.name}`], number = Math.floor(item.number ?? 0)
  if (!link || number < 1) return
  saved.pending[link.id] = Math.max(number, saved.pending[link.id] ?? 0); keep('pending'); sendPending()
}
const plainTitle = (s) => (s ?? '').replace(/\([^)]*\)|\[[^\]]*]/g, ' ').toLowerCase().replace(/[^\p{L}\p{N}]/gu, '')
const mediaType = (kind) => (kind === 'anime' ? 'ANIME' : 'MANGA')
async function autoLink(kind, series) {
  for (const s of series) {
    const key = `${kind}:${s.name}`, wanted = plainTitle(s.name)
    if (!me || key in saved.links || !wanted) continue
    try {
      const d = await gql('query($s:String,$t:MediaType){Page(perPage:15){media(type:$t,search:$s,sort:SEARCH_MATCH){id title{userPreferred romaji english native} synonyms coverImage{large}}}}', { s: s.name, t: mediaType(kind) })
      const hit = d.Page.media.filter((m) => [...Object.values(m.title), ...m.synonyms].some((t) => plainTitle(t) === wanted))
      // null remembers that there was no clear match
      saved.links[key] = hit.length === 1 ? { id: hit[0].id, title: hit[0].title.userPreferred, cover: hit[0].coverImage.large } : null
    } catch { break }
  }
  keep('links')
}

/* ---------- pieces ---------- */
const img = (u, t) => (https(u) || u?.startsWith('/server/') ? `<img src="${esc(u)}" alt="" loading="lazy">` : `<div class="noimg">${esc(t)}</div>`)
const prog = (e, m) => `${e.progress}${total(m) ? ` of ${total(m)}` : ''} ${isAnime(m) ? 'watched' : 'read'}`
const card = (m, sub) => `<a class="card" href="#media/${+m.id}">${img(m.coverImage?.large, m.title.userPreferred)}<b>${esc(m.title.userPreferred)}</b>${sub ? `<small>${esc(sub)}</small>` : ''}</a>`
const rail = (title, html) => (html ? `<section><h2>${esc(title)}</h2><div class="rail">${html}</div></section>` : '')
const fail = (m) => `<div class="empty"><p>${esc(m)}</p><button class="btn" data-act="again">Try again</button></div>`
const loading = '<div class="empty"><p class="mute">Loading</p></div>'
const toggle = () => `<div class="row"><button class="btn" data-act="manga" aria-pressed="${!anime}">Manga</button><button class="btn" data-act="anime" aria-pressed="${anime}">Anime</button></div>`
const needLogin = () => '<div class="empty"><h1>Log in to AniList</h1><p>Your lists, progress and alerts come from your AniList account. Your browser opens, and after you approve it you come back here.</p><button class="btn pri" data-act="login">Log in with AniList</button></div>'
function hero(m, e, tag = 'a') {
  return `<${tag} class="hero"${tag === 'a' ? ` href="#media/${+m.id}"` : ''}><div class="bg${m.bannerImage ? '' : ' blur'}"></div>${img(m.coverImage?.large, '')}<div class="grow"><h1>${esc(m.title.userPreferred)}</h1>${e ? `<p>${esc(prog(e, m))}</p>${total(m) ? `<div class="bar"><i style="width:${Math.min(100, e.progress / total(m) * 100)}%"></i></div>` : ''}` : ''}</div></${tag}>`
}
function paintHero(m) { const u = https(m.bannerImage || m.coverImage?.large); if (u) $('.hero .bg').style.backgroundImage = `url("${encodeURI(u).replace(/"/g, '%22')}")` }

/* ---------- screens ---------- */
const NAV = { home: 'Home', list: 'My list', discover: 'Discover', calendar: 'Airing calendar', manga: 'Manga files', server: 'Library', browse: 'Browse', videos: 'Videos', profile: 'Profile', settings: 'Settings' }
const pages = {}
let turn = 0, heroTimer
pages.home = async (live) => {
  if (!me) { view.innerHTML = needLogin(); return }
  view.innerHTML = loading
  const list = await getList(type(), true)
  const shelf = 'type:$t,isAdult:false,format_not_in:[NOVEL,MUSIC]'
  const d = await gql(`query($t:MediaType){trending:Page(perPage:25){media(${shelf},sort:TRENDING_DESC){${M}}} popular:Page(perPage:25){media(${shelf},status:RELEASING,sort:POPULARITY_DESC){${M}}} top:Page(perPage:25){media(${shelf},sort:SCORE_DESC){${M}}}}`, { t: type() })
  if (!live()) return
  const cur = list.filter((e) => e.status === 'CURRENT' || e.status === 'REPEATING'), plan = list.filter((e) => e.status === 'PLANNING')
  const heroes = (cur.length ? cur : d.trending.media.map((media) => ({ media }))).slice(0, 5)
  const shelves = (x) => x.media.map((m) => card(m)).join('')
  view.innerHTML = `<div id="hero"></div><div class="pad" style="padding-top:18px">${toggle()}</div>${rail(STATUS(anime).CURRENT, cur.map((e) => card(e.media, prog(e, e.media))).join(''))}${missedRail(cur)}${rail(STATUS(anime).PLANNING, plan.slice(0, 40).map((e) => card(e.media)).join(''))}${rail('Trending on AniList', shelves(d.trending))}${rail('Popular right now', shelves(d.popular))}${rail('Top rated', shelves(d.top))}`
  const recent = Object.values(saved.recent).filter((r) => (r.kind === 'anime') === anime && (r.kind !== 'server' || saved.server)).sort((a, b) => b.time - a.time)
  if (recent.length) $('#hero').nextElementSibling.insertAdjacentHTML('afterend', rail(anime ? 'Continue watching' : 'Continue reading', recent.map((r) => `<button class="card" data-resume="${esc(seriesHash(r.kind, r.name, +r.id))}">${img(r.cover, r.title)}<b>${esc(r.title)}</b><small>Last opened: ${esc(r.item)}</small></button>`).join('')))
  let i = 0
  const show = () => { const h = heroes[i++ % heroes.length]; $('#hero').innerHTML = hero(h.media, h.status ? h : null); paintHero(h.media) }
  if (heroes.length) { show(); if (heroes.length > 1) heroTimer = setInterval(() => { if (!document.hidden && !$('#hero').matches(':hover,:focus-within')) show() }, 7000) }
}
let tab = 'CURRENT', order = 'updated', filter = ''
const ORDERS = { updated: ['Last updated', (a, b) => b.updatedAt - a.updatedAt], title: ['Title', (a, b) => collator.compare(a.media.title.userPreferred, b.media.title.userPreferred)], score: ['Your score', (a, b) => b.score - a.score], progress: ['Progress', (a, b) => b.progress - a.progress] }
pages.list = async (live) => {
  if (!me) { view.innerHTML = needLogin(); return }
  view.innerHTML = loading
  const all = await getList()
  if (!live()) return
  view.innerHTML = `<div class="pad stack"><div class="row between"><h1>My ${anime ? 'anime' : 'manga'} list</h1>${toggle()}</div><div class="row">${Object.entries(STATUS(anime)).map(([k, v]) => `<button class="btn" data-tab="${k}" aria-pressed="${k === tab}">${v} (${all.filter((e) => e.status === k).length})</button>`).join('')}</div><div class="row"><input id="filter" class="grow" placeholder="Filter by title" aria-label="Filter by title" value="${esc(filter)}"><select id="order" aria-label="Sort by">${Object.entries(ORDERS).map(([k, v]) => `<option value="${k}"${k === order ? ' selected' : ''}>${v[0]}</option>`).join('')}</select></div></div><div class="grid" id="grid"></div>`
  const draw = () => {
    const shown = all.filter((e) => e.status === tab && e.media.title.userPreferred.toLowerCase().includes(filter.trim().toLowerCase())).sort(ORDERS[order][1])
    $('#grid').innerHTML = shown.map((e) => card(e.media, prog(e, e.media))).join('') || '<p class="mute">Nothing in this list.</p>'
  }
  draw()
  $('#filter').oninput = (e) => { filter = e.target.value; draw() }
  $('#order').onchange = (e) => { order = e.target.value; draw() }
  view.querySelectorAll('[data-tab]').forEach((b) => { b.onclick = () => { tab = b.dataset.tab; view.querySelectorAll('[data-tab]').forEach((x) => x.setAttribute('aria-pressed', x === b)); draw() } })
}
const SORTS = { TRENDING_DESC: 'Trending', POPULARITY_DESC: 'Popular', SCORE_DESC: 'Top rated', START_DATE_DESC: 'Newest' }
const GENRES = ['Action', 'Adventure', 'Comedy', 'Drama', 'Fantasy', 'Horror', 'Mahou Shoujo', 'Mecha', 'Music', 'Mystery', 'Psychological', 'Romance', 'Sci-Fi', 'Slice of Life', 'Sports', 'Supernatural', 'Thriller']
let sort = 'TRENDING_DESC', genre = '', search = ''
const browse = (v) => gql(`query($p:Int,$t:MediaType,$s:String,$g:String,$o:[MediaSort]){Page(page:$p,perPage:40){pageInfo{hasNextPage} media(type:$t,isAdult:false,format_not_in:[NOVEL,MUSIC],search:$s,genre:$g,sort:$o){${M}}}}`, v)
pages.discover = async (live) => {
  view.innerHTML = `<div class="pad stack"><div class="row between"><h1>Discover</h1>${toggle()}</div><form class="row" id="find"><input name="q" class="grow" type="search" placeholder="Search AniList" aria-label="Search AniList" value="${esc(search)}"><select name="g" aria-label="Genre"><option value="">All genres</option>${GENRES.map((g) => `<option${g === genre ? ' selected' : ''}>${g}</option>`).join('')}</select><button class="btn pri">Search</button></form><div class="row">${Object.entries(SORTS).map(([k, v]) => `<button class="btn" data-sort="${k}" aria-pressed="${!search && k === sort}">${v}</button>`).join('')}</div></div><div class="grid" id="grid"></div><div class="pad" id="foot">Loading</div>`
  $('#find').onsubmit = (e) => { e.preventDefault(); search = e.target.q.value.trim(); genre = e.target.g.value; route() }
  $('#find').g.onchange = (e) => { genre = e.target.value; route() }
  view.querySelectorAll('[data-sort]').forEach((b) => { b.onclick = () => { sort = b.dataset.sort; search = ''; route() } })
  let p = 1
  const more = async () => {
    const foot = $('#foot')
    try {
      const d = await browse({ p, t: type(), s: search || undefined, g: genre || undefined, o: [search ? 'SEARCH_MATCH' : sort] })
      if (!live()) return
      $('#grid').insertAdjacentHTML('beforeend', d.Page.media.map((m) => card(m, m.averageScore ? `${m.averageScore}%` : '')).join(''))
      foot.innerHTML = d.Page.pageInfo.hasNextPage ? '<button class="btn">Show more</button>' : p === 1 && !d.Page.media.length ? 'Nothing found.' : ''
      p++
    } catch (e) { if (!live()) return; foot.innerHTML = `<p>${esc(e.message)}</p><button class="btn">Try again</button>` }
    const b = $('button', foot); if (b) b.onclick = () => { b.disabled = true; more() }
  }
  await more()
}
let day = 0, mine = true
pages.calendar = async (live) => {
  const date = (i) => { const d = new Date(); d.setHours(0, 0, 0, 0); d.setDate(d.getDate() + i); return d }
  const head = `<div class="pad stack"><h1>Airing calendar</h1><div class="row">${Array.from({ length: 7 }, (_, i) => `<button class="btn" data-day="${i}" aria-pressed="${i === day}">${i ? date(i).toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'short' }) : 'Today'}</button>`).join('')}</div>${me ? `<div class="row"><button class="btn" data-mine="1" aria-pressed="${mine}">My list</button><button class="btn" data-mine="" aria-pressed="${!mine}">All anime</button></div>` : ''}</div>`
  const wire = () => { view.querySelectorAll('[data-day]').forEach((b) => { b.onclick = () => { day = +b.dataset.day; route() } }); view.querySelectorAll('[data-mine]').forEach((b) => { b.onclick = () => { mine = !!b.dataset.mine; route() } }) }
  view.innerHTML = head + loading; wire()
  const own = me && mine ? await getList('ANIME') : []
  const ids = me && mine ? own.filter((e) => ['CURRENT', 'REPEATING', 'PLANNING'].includes(e.status)).map((e) => e.media.id) : undefined
  const items = []
  if (!ids || ids.length) for (let p = 1; p <= 3; p++) {
    const d = await gql(`query($p:Int,$a:Int,$b:Int,$ids:[Int]){Page(page:$p,perPage:50){pageInfo{hasNextPage} airingSchedules(airingAt_greater:$a,airingAt_lesser:$b,mediaId_in:$ids,sort:TIME){airingAt episode media{${M} isAdult}}}}`, { p, a: date(day) / 1000 - 1, b: date(day + 1) / 1000, ids })
    items.push(...d.Page.airingSchedules.filter((x) => x.media && !x.media.isAdult))
    if (!d.Page.pageInfo.hasNextPage) break
  }
  if (!live()) return
  view.innerHTML = head + (day === 0 ? missedRail(own) : '') + '<div style="margin-top:18px">' + (items.map((x) => `<a class="air" href="#media/${+x.media.id}"><time class="${x.airingAt * 1000 < Date.now() ? 'mute' : ''}">${new Date(x.airingAt * 1000).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}</time>${img(x.media.coverImage?.large, '')}<span><b>${esc(x.media.title.userPreferred)}</b><br><span class="mute">Episode ${+x.episode}</span></span></a>`).join('') || '<p class="pad mute">No episodes on this day.</p>') + '</div>'; wire()
}
pages.profile = async (live) => {
  if (!me) { view.innerHTML = needLogin(); return }
  view.innerHTML = loading
  const S = 'count meanScore statuses{status count} genres(limit:6,sort:COUNT_DESC){genre count}'
  const v = (await gql(`{Viewer{id name avatar{large} bannerImage siteUrl favourites{anime(perPage:25){nodes{${M}}} manga(perPage:25){nodes{${M}}}} statistics{anime{${S} episodesWatched minutesWatched} manga{${S} chaptersRead volumesRead}}}}`)).Viewer
  if (!live()) return
  const s = v.statistics[anime ? 'anime' : 'manga'], names = STATUS(anime)
  const row = (n, c) => `<div class="count"><span>${esc(n)}</span><div class="bar"><i style="width:${s.count ? c / s.count * 100 : 0}%"></i></div><b>${+c}</b></div>`
  view.innerHTML = `${hero({ title: { userPreferred: v.name }, coverImage: v.avatar, bannerImage: v.bannerImage }, null, 'div')}<div class="pad stack"><div class="row between">${toggle()}<button class="btn" data-url="${esc(https(v.siteUrl))}">View on AniList</button></div><div class="stats">${[[s.count, anime ? 'Anime' : 'Manga'], anime ? [s.episodesWatched, 'Episodes watched'] : [s.chaptersRead, 'Chapters read'], anime ? [Math.round(s.minutesWatched / 1440), 'Days watched'] : [s.volumesRead, 'Volumes read'], [`${s.meanScore}%`, 'Mean score']].map(([n, l]) => `<div><b>${esc(n)}</b>${l}</div>`).join('')}</div><div>${s.statuses.map((x) => row(names[x.status] ?? x.status, x.count)).join('')}</div>${s.genres.length ? `<h2>Top genres</h2><div>${s.genres.map((x) => row(x.genre, x.count)).join('')}</div>` : ''}</div>${rail('Favourites', v.favourites[anime ? 'anime' : 'manga'].nodes.map((m) => card(m)).join(''))}`
  paintHero({ bannerImage: v.bannerImage, coverImage: v.avatar })
}
const plainText = (h) => new DOMParser().parseFromString(String(h || '').replace(/<br\s*\/?>/gi, '\n'), 'text/html').body.textContent.replace(/\n{3,}/g, '\n\n').trim()
const embed = (link) => {
  try {
    const u = new URL(link), yt = /^(www\.|m\.)?youtube\.com$/.test(u.hostname), ok = (x) => x && /^[\w-]{6,64}$/.test(x) && x
    const l = yt && ok(u.searchParams.get('list')), v = ok(yt ? u.searchParams.get('v') : u.hostname === 'youtu.be' ? u.pathname.slice(1) : null)
    return l ? `https://www.youtube.com/embed/videoseries?list=${l}&rel=0` : v ? `https://www.youtube.com/embed/${v}?rel=0` : null
  } catch { return null }
}
let askAfter = null
pages.media = async (live, id) => {
  view.innerHTML = loading
  const m = (await gql(`query($id:Int){Media(id:$id){${M} ${NAMES} description genres siteUrl startDate{year} nextAiringEpisode{episode airingAt} externalLinks{url site type language} streamingEpisodes{title thumbnail url site} mediaListEntry{${E}} characters(sort:[ROLE,RELEVANCE],perPage:15){nodes{name{userPreferred} image{large}}} relations{nodes{${M} isAdult}} recommendations(sort:RATING_DESC,perPage:15){nodes{mediaRecommendation{${M} isAdult}}}}}`, { id: +id })).Media
  if (!live()) return
  const a = isAnime(m), names = STATUS(a), links = (m.externalLinks ?? []).filter((l) => l.type === 'STREAMING' && https(l.url))
  const episodes = (m.streamingEpisodes ?? []).filter((x) => https(x.url)).sort((x, y) => collator.compare(x.title, y.title))
  const kind = a ? 'anime' : 'manga', local = Object.entries(saved.links).find(([k, l]) => l?.id === m.id && k.startsWith(kind + ':'))?.[0].slice(kind.length + 1)
  let onServer = null, looked = a || !saved.server
  const findOnServer = async () => {
    try {
      const wanted = new Set([m.title.userPreferred, ...Object.values(m.names ?? {}), ...(m.synonyms ?? [])].map(plainTitle).filter(Boolean)), linked = (x) => saved.links[`server:${x.name}`]
      const all = await server('library')
      onServer = all.find((x) => linked(x)?.id === m.id) ?? all.find((x) => !linked(x) && wanted.has(plainTitle(x.name))) ?? null
      if (onServer && !linked(onServer)) { saved.links[`server:${onServer.name}`] = { id: m.id, title: m.title.userPreferred, cover: m.coverImage.large }; keep('links') }
    } catch { /* Suwayomi is not running */ }
    looked = true
    if (live()) { const y = view.scrollTop; draw(); view.scrollTop = y }
  }
  const draw = () => {
    const e = m.mediaListEntry
    view.innerHTML = `${hero(m, null, 'div')}<div class="detail"><div class="stack">${local ? `<a class="btn pri" href="#${a ? 'videos' : 'manga'}/${encodeURIComponent(local)}">${a ? 'Play from this computer' : 'Read from this computer'}</a>` : ''}
    ${onServer ? `<button class="btn pri" data-resume="server/${+onServer.id}">${m.mediaListEntry?.progress ? 'Continue reading' : 'Start reading'}</button><a class="btn" href="#server/${+onServer.id}">All chapters</a>` : !a && looked ? '<button class="btn pri" id="src">Find in my sources</button>' : ''}${me ? `<div class="step"><button class="btn" id="dn" aria-label="One less"${e?.progress ? '' : ' disabled'}>−</button><b>${e?.progress ?? 0}${total(m) ? ` of ${total(m)}` : ''}</b><button class="btn" id="up" aria-label="One more">+</button></div><select id="st" aria-label="Status"><option value="">Not on your list</option>${Object.entries(names).map(([k, v]) => `<option value="${k}"${e?.status === k ? ' selected' : ''}>${v}</option>`).join('')}</select><select id="sc" aria-label="Your score"><option value="0">No score</option>${Array.from({ length: 20 }, (_, i) => 100 - i * 5).map((n) => `<option value="${n}"${e && Math.round(e.score / 5) * 5 === n ? ' selected' : ''}>${n / 10} out of 10</option>`).join('')}</select>` : '<button class="btn pri" data-act="login">Log in to track this</button>'}
    ${m.nextAiringEpisode ? `<p><b>Episode ${+m.nextAiringEpisode.episode}</b><br>${new Date(m.nextAiringEpisode.airingAt * 1000).toLocaleString([], { weekday: 'long', day: 'numeric', month: 'long', hour: '2-digit', minute: '2-digit' })}</p>` : ''}
    <p class="mute">${esc([m.averageScore && `${m.averageScore}%`, { RELEASING: 'Ongoing', FINISHED: 'Finished', HIATUS: 'On hiatus', CANCELLED: 'Cancelled', NOT_YET_RELEASED: 'Not out yet' }[m.status], m.startDate?.year].filter(Boolean).join(', '))}</p></div>
    <div class="stack">${links.length ? `<h2>${a ? 'Watch' : 'Read'} officially</h2><div class="row">${links.map((l) => `<button class="btn" data-official="${esc(l.url)}">${esc([l.site, l.language].filter(Boolean).join(', '))}</button>`).join('')}</div>` : ''}<p class="desc">${esc(plainText(m.description))}</p><p class="mute">${esc((m.genres ?? []).join(', '))}</p><div><button class="btn" data-url="${esc(https(m.siteUrl))}">View on AniList</button></div></div></div>
    ${episodes.length ? `<section><h2>Official episodes</h2><div class="rail wide">${episodes.map((x) => `<button class="card wide" data-official="${esc(x.url)}">${img(x.thumbnail, x.title)}<b>${esc(x.title)}</b><small>${esc(x.site)}</small></button>`).join('')}</div></section>` : ''}
    ${rail('Characters', (m.characters?.nodes ?? []).map((c) => `<div class="card" style="cursor:default">${img(c.image?.large, '')}<b>${esc(c.name.userPreferred)}</b></div>`).join(''))}${rail('Related', (m.relations?.nodes ?? []).filter((x) => !x.isAdult).map((x) => card(x)).join(''))}${rail('Recommendations', (m.recommendations?.nodes ?? []).map((n) => n.mediaRecommendation).filter((x) => x && !x.isAdult && x.type === m.type).map((x) => card(x)).join(''))}`
    paintHero(m)
    if ($('#src')) $('#src').onclick = () => { wanted = { id: m.id, title: m.title.userPreferred, cover: m.coverImage.large }; location.hash = `browse/search/${encodeURIComponent(m.names?.english || m.names?.romaji || m.title.userPreferred)}` }
    const store = async (v) => { view.querySelectorAll('.step button,select').forEach((x) => { x.disabled = true }); try { m.mediaListEntry = await saveEntry(m.id, v) } catch (x) { toast(x.message) } if (live()) { const y = view.scrollTop; draw(); view.scrollTop = y } }
    const to = (n) => store({ progress: n, status: total(m) && n >= total(m) ? 'COMPLETED' : e?.status === 'REPEATING' ? 'REPEATING' : 'CURRENT' })
    if (me) { $('#up').onclick = () => to((e?.progress ?? 0) + 1); $('#dn').onclick = () => to(e.progress - 1); $('#st').onchange = (x) => (x.target.value ? store({ status: x.target.value }) : draw()); $('#sc').onchange = (x) => store({ scoreRaw: +x.target.value, ...(e ? {} : { status: 'PLANNING' }) }) }
    view.querySelectorAll('[data-official]').forEach((b) => { b.onclick = () => {
      const url = b.dataset.official, ask = me && (() => progressDialog(a, (m.mediaListEntry?.progress ?? 0) + 1, to))
      if (embed(url)) playOfficial(url, m.title.userPreferred, ask); else { riwaq.openUrl(url); askAfter = ask && { ask, at: Date.now(), hash: location.hash } }
    } })
  }
  draw()
  if (!looked) findOnServer()
}
addEventListener('focus', () => { const x = askAfter; if (!x || Date.now() - x.at < 20000) return; askAfter = null; if (x.hash === location.hash) x.ask() })
function progressDialog(a, suggested, save) {
  dlg.innerHTML = `<form class="stack"><h2>Which ${a ? 'episode' : 'chapter'} did you finish?</h2><input name="n" type="number" min="1" value="${+suggested}" aria-label="Number" required><div class="row"><button class="btn pri">Save</button><button class="btn" type="button">Not now</button></div></form>`
  $('form', dlg).onsubmit = (e) => { e.preventDefault(); dlg.close(); save(Math.floor(+e.target.n.value)) }
  $('button[type=button]', dlg).onclick = () => dlg.close(); dlg.showModal()
}

/* ---------- manga files and videos ---------- */
const COPY = { manga: { title: 'Manga files', text: 'Choose the folder with your CBZ or ZIP chapters. Use one folder per series.', verb: 'Read' }, anime: { title: 'Videos', text: 'Choose the folder with your anime videos. Use one folder per series.', verb: 'Play' } }
async function libraryPage(kind, route_, live, name) {
  view.innerHTML = loading
  const series = await scan(kind, !name)
  if (!live()) return
  const c = COPY[kind]
  if (!name) {
    const draw = () => {
      view.innerHTML = saved.folders[kind] ? `<div class="pad stack"><div class="row between"><h1>${c.title}</h1><button class="btn" id="pick">Change folder</button></div><p class="mute">${esc(saved.folders[kind])}</p></div>${series.length ? `<div class="grid">${series.map((s) => { const l = saved.links[`${kind}:${s.name}`], n = s.items.filter((i) => mark(kind, i.key).done).length; return `<a class="card" href="#${route_}/${encodeURIComponent(s.name)}">${img(l?.cover, s.name)}<b>${esc(l?.title ?? s.name)}</b><small>${n} of ${s.items.length} done</small></a>` }).join('')}</div>` : '<div class="empty"><p>No files found in this folder. Add some and open this page again.</p></div>'}` : `<div class="empty"><h1>${c.title}</h1><p>${c.text}</p><button class="btn pri" id="pick">Choose folder</button></div>`
      $('#pick').onclick = async () => { saved.folders[kind] = await riwaq.pickFolder(kind); route() }
    }
    draw(); await autoLink(kind, series); if (live()) draw(); return
  }
  const s = series.find((x) => x.name === name)
  if (!s) { view.innerHTML = '<div class="empty"><p>This series is not in the folder anymore.</p></div>'; return }
  s.reached = await findReached(s)
  if (live()) seriesView(s)
}
function seriesView(s, extra = '') {
  const kind = s.kind, verb = kind === 'anime' ? 'Play' : 'Read', l = saved.links[`${kind}:${s.name}`]
  const open = (i) => (kind === 'anime' ? playVideo(s, i) : read(s, i)), unread = s.items.find((i) => !getMark(s, i).done), next = unread ?? s.items[0]
  view.innerHTML = `<div class="detail" style="padding-top:32px"><div>${img(l?.cover || s.cover, s.name)}</div><div class="stack"><h1>${esc(l?.title ?? s.name)}</h1><div class="row">${next ? `<button class="btn pri" id="next">${verb} ${esc(next.name)}${unread ? '' : ' again'}</button>` : ''}${l ? `<a class="btn" href="#media/${+l.id}">AniList page</a>` : ''}<button class="btn" id="link">${l ? 'Change AniList link' : 'Link to AniList'}</button>${extra}</div>${s.source || s.author ? `<p class="mute">${esc([s.author, s.source].filter(Boolean).join(', '))}</p>` : ''}${s.description ? `<details><summary>About this manga</summary><p class="desc">${esc(plainText(s.description))}</p></details>` : ''}<ul class="list">${s.items.map((i, n) => { const p = getMark(s, i); return `<li><button class="go${p.done ? ' done' : ''}" data-n="${n}">${esc(i.name)}${p.label ? `<small>${esc(p.label)}</small>` : ''}</button><button class="btn" data-done="${n}"${onAniList(s, i) ? ' hidden' : ''}>${p.done ? 'Mark not done' : 'Mark done'}</button></li>` }).join('') || '<li>No chapters yet.</li>'}</ul></div></div>`
  if (next) $('#next').onclick = () => open(next)
  if (startNext) { startNext = false; if (unread) open(unread); else if (next) toast(kind === 'anime' ? 'You have seen every episode here.' : 'You are up to date.') }
  $('#link').onclick = () => linker(kind, s.name)
  view.querySelectorAll('[data-n]').forEach((b) => { b.onclick = () => open(s.items[+b.dataset.n]) })
  view.querySelectorAll('[data-done]').forEach((b) => { b.onclick = async () => { const i = s.items[+b.dataset.done], y = view.scrollTop; putMark(s, i, { done: !getMark(s, i).done }); await route(); view.scrollTop = y } })
}

/* ---------- Suwayomi ---------- */
async function server(name, ...args) { const r = await riwaq.server[name](...args); if (r.error) throw new Error(r.error); return r.data }
let serverFilter = ''
/** Shows the way to get Suwayomi running, and is true once it is there. */
async function needServer(live) {
  view.innerHTML = '<div class="empty"><p class="mute">Opening your manga. The first time can take a minute.</p></div>'
  if (saved.server) return true
  const r = await riwaq.startServer()
  if (r.data) saved.server = r.data
  if (!live()) return false
  if (r.error) connectForm(r.error)
  return !r.error
}
/** AniList entry that the user is looking for in the sources. */
let wanted = null
pages.server = async (live, id) => {
  if (!await needServer(live)) return
  if (unsaved.size) await saveToServer()
  if (id) {
    let data = await server('series', +id)
    if (!data.items.length) { await server('refresh', +id); data = await server('series', +id) }
    const s = { ...data, kind: 'server' }, key = `server:${s.name}`
    if (wanted) {
      saved.links[key] = wanted; wanted = null; keep('links')
      if (!s.saved) { await server('setLibrary', s.id, true); s.saved = true; toast('Linked to AniList and added to your library') }
    }
    for (const i of s.items) if (!i.done && i.at > 0) i.label = `At page ${i.at + 1}${i.count > 0 ? ` of ${i.count}` : ''}`
    if (s.anilist && !saved.links[key]) { saved.links[key] = { id: s.anilist, title: s.name, cover: '' }; keep('links') }
    if (!live()) return
    s.reached = await findReached(s)
    if (!live()) return
    const draw = () => {
      const behind = s.items.filter((i) => onAniList(s, i))
      seriesView(s, `<button class="btn" id="lib">${s.saved ? 'Remove from library' : 'Add to library'}</button><button class="btn" id="fetch">Check for new chapters</button>${behind.length ? '<button class="btn" id="catch">Mark them read in Suwayomi too</button>' : ''}`)
      $('#lib').onclick = async (e) => { e.target.disabled = true; try { await server('setLibrary', s.id, !s.saved); s.saved = !s.saved } catch (x) { toast(x.message) } if (live()) draw() }
      if (behind.length) $('#catch').onclick = async (e) => { e.target.disabled = true; try { await server('markRead', behind.map((i) => i.id)); if (live()) route() } catch (x) { toast(x.message); if (live()) draw() } }
      $('#fetch').onclick = async (e) => { e.target.disabled = true; e.target.textContent = 'Checking'; try { await server('refresh', s.id); if (live()) route() } catch (x) { toast(x.message); if (live()) draw() } }
    }
    if (startNext && !(key in saved.links)) { await autoLink('server', [s]); s.reached = await findReached(s); if (!live()) return }
    draw()
    if (!(key in saved.links)) { await autoLink('server', [s]); s.reached = await findReached(s); if (live() && saved.links[key] && stage.hidden && !dlg.open) draw() }
    return
  }
  const all = (await server('library')).sort((a, b) => collator.compare(a.name, b.name))
  if (!live()) return
  view.innerHTML = `<div class="pad stack"><div class="row between"><h1>Library</h1><a class="btn" href="#browse">Browse sources</a></div>${all.length ? `<input id="filter" placeholder="Filter by title" aria-label="Filter by title" value="${esc(serverFilter)}">` : '<p>Your library is empty. Open a manga in Browse and press Add to library.</p>'}</div><div class="grid" id="grid"></div>`
  const draw = () => { $('#grid').innerHTML = all.filter((m) => m.name.toLowerCase().includes(serverFilter.trim().toLowerCase())).map((m) => `<a class="card" href="#server/${+m.id}">${img(m.cover, m.name)}<b>${esc(m.name)}</b><small>${m.unread ? `${+m.unread} unread` : 'All read'}</small></a>`).join('') }
  draw(); if (all.length) $('#filter').oninput = (e) => { serverFilter = e.target.value; draw() }
}
/* ---------- sources and extensions ---------- */
const LANG = (code) => { if (code === 'all') return 'Several languages'; try { return new Intl.DisplayNames(['en'], { type: 'language' }).of(code) ?? code } catch { return code } }
const langOf = () => saved.settings.lang ?? 'en'
const shownHere = (x) => (langOf() === '' || x.lang === langOf() || x.lang === 'all') && (saved.settings.adult || !x.adult)
function langPicker(all) {
  const codes = [...new Set(['en', 'ar', ...all.map((x) => x.lang)])].filter((c) => c !== 'all').sort((a, b) => collator.compare(LANG(a), LANG(b)))
  return `<select id="lang" aria-label="Language"><option value="">All languages</option>${codes.map((c) => `<option value="${esc(c)}"${c === langOf() ? ' selected' : ''}>${esc(LANG(c))}</option>`).join('')}</select><label class="check"><input type="checkbox" id="adult"${saved.settings.adult ? ' checked' : ''}>Show 18+</label>`
}
const wirePicker = (draw) => { $('#lang').onchange = (e) => { saved.settings.lang = e.target.value; keep('settings'); draw() }; $('#adult').onchange = (e) => { saved.settings.adult = e.target.checked; keep('settings'); draw() } }
const sourceRow = (x, sub, extra = '') => `${img(x.icon, '')}<span class="grow"><b>${esc(x.name)}</b><small>${esc(sub)}</small></span>${extra}`
const mangaCard = (m) => `<a class="card" href="#server/${+m.id}">${img(m.cover, m.name)}<b>${esc(m.name)}</b>${m.saved ? '<small>In your library</small>' : ''}</a>`
const BROWSE = { '': 'Sources', extensions: 'Extensions', repos: 'Repositories' }
const browseHead = (tab, title = 'Browse') => `<div class="row between"><h1>${esc(title)}</h1><div class="row">${Object.entries(BROWSE).map(([k, v]) => `<a class="btn${k === tab ? ' pri' : ''}" href="#browse${k ? '/' + k : ''}">${v}</a>`).join('')}</div></div>`

pages.browse = async (live, tab = '') => {
  if (!await needServer(live)) return
  if (tab === 'extensions') return extensionsPage(live)
  if (tab === 'repos') return reposPage(live)
  const query = tab.startsWith('search/') ? tab.slice(7) : ''
  if (!query) wanted = null
  const all = await server('sources')
  if (!live()) return
  view.innerHTML = `<div class="pad stack">${browseHead('')}${all.length ? `<form class="row" id="find"><input name="q" type="search" class="grow" placeholder="Search in all these sources" aria-label="Search in all these sources" value="${esc(query)}"><button class="btn pri">Search</button></form><div class="row">${langPicker(all)}</div>` : ''}${wanted ? `<p>Pick the right <b>${esc(wanted.title)}</b>. It gets linked to your AniList and added to your library.</p>` : ''}</div><div id="out" style="margin-top:14px"></div>`
  const out = $('#out')
  if (!all.length) { out.innerHTML = '<div class="empty"><p>You have no sources yet. First add a repository. Then press Install on an extension, and its source shows up here.</p><div class="row"><a class="btn pri" href="#browse/extensions">Extensions</a><a class="btn" href="#browse/repos">Repositories</a></div></div>'; return }
  $('#find').onsubmit = (e) => { e.preventDefault(); const q = e.target.q.value.trim(); wanted = null; location.hash = q ? `browse/search/${encodeURIComponent(q)}` : 'browse' }
  let run = 0
  const draw = async () => {
    const mine = ++run, shown = all.filter(shownHere).sort((a, b) => collator.compare(a.name, b.name) || collator.compare(a.lang, b.lang))
    if (!shown.length) { out.innerHTML = `<p class="pad mute">None of your ${all.length} sources match these settings. Choose another language above${saved.settings.adult ? '' : ', or show 18+'}.</p>`; return }
    if (!query) { out.innerHTML = shown.map((x) => `<a class="src" href="#source/${esc(x.id)}">${sourceRow(x, LANG(x.lang))}</a>`).join(''); return }
    out.innerHTML = shown.map((x, i) => `<section data-s="${i}"><h2>${esc(x.title)}</h2><p class="pad mute" style="padding-top:8px">Searching</p></section>`).join('')
    const queue = shown.map((x, i) => [x, i])
    // A few at a time, so that the sources are not flooded
    await Promise.all(Array.from({ length: 4 }, async () => {
      for (let next; (next = queue.shift());) {
        const [x, i] = next
        let html
        try { const r = await server('browse', x.id, 'SEARCH', 1, query); html = r.manga.length ? `<div class="rail">${r.manga.slice(0, 20).map(mangaCard).join('')}</div>` : '<p class="pad mute" style="padding-top:8px">Nothing found</p>' } catch (e) { html = `<p class="pad mute" style="padding-top:8px">${esc(e.message)}</p>` }
        if (!live() || mine !== run) return
        const box = $(`[data-s="${i}"]`, out); box.innerHTML = `<h2>${esc(x.title)}</h2>${html}`
      }
    }))
  }
  wirePicker(draw); await draw()
}
pages.source = async (live, arg = '') => {
  if (!await needServer(live)) return
  const [id, mode = 'popular', ...rest] = arg.split('/'), query = rest.join('/')
  const source = (await server('sources')).find((x) => x.id === id)
  if (!live()) return
  if (!source) { view.innerHTML = '<div class="empty"><p>This source is not installed anymore.</p><a class="btn" href="#browse">Back to sources</a></div>'; return }
  const link = (m, label) => `<a class="btn${m === mode ? ' pri' : ''}" href="#source/${esc(id)}/${m}">${label}</a>`
  view.innerHTML = `<div class="pad stack"><div class="row"><a class="btn" href="#browse">Back</a><h1>${esc(source.title)}</h1></div><form class="row" id="find"><input name="q" type="search" class="grow" placeholder="Search in this source" aria-label="Search in this source" value="${esc(query)}"><button class="btn pri">Search</button></form><div class="row">${link('popular', 'Popular')}${source.latest ? link('latest', 'Latest') : ''}</div></div><div class="grid" id="grid"></div><div class="pad" id="foot">Loading</div>`
  $('#find').onsubmit = (e) => { e.preventDefault(); const q = e.target.q.value.trim(); location.hash = q ? `source/${id}/search/${encodeURIComponent(q)}` : `source/${id}` }
  let page = 1
  const more = async () => {
    const foot = $('#foot')
    try {
      const r = await server('browse', id, { latest: 'LATEST', search: 'SEARCH' }[mode] ?? 'POPULAR', page, query)
      if (!live()) return
      $('#grid').insertAdjacentHTML('beforeend', r.manga.map(mangaCard).join(''))
      foot.innerHTML = r.more ? '<button class="btn">Show more</button>' : page === 1 && !r.manga.length ? 'Nothing found.' : ''
      page++
    } catch (e) { if (!live()) return; foot.innerHTML = `<p>${esc(e.message)}</p><button class="btn">Try again</button>` }
    const b = $('button', foot); if (b) b.onclick = () => { b.disabled = true; more() }
  }
  await more()
}
let extensionFilter = ''
async function extensionsPage(live) {
  let all, problem = ''
  try { all = await server('fetchExtensions') } catch (e) { problem = e.message; all = await server('extensions') }
  // Installed ones from a removed repository are only in the full list
  const extra = problem ? [] : await server('extensions'); all = [...new Map([...extra, ...all].map((x) => [x.id, x])).values()]
  if (!live()) return
  view.innerHTML = `<div class="pad stack">${browseHead('extensions')}${problem ? `<p>${esc(problem)}</p>` : ''}${all.length ? `<div class="row"><input id="filter" class="grow" placeholder="Filter by name" aria-label="Filter by name" value="${esc(extensionFilter)}">${langPicker(all)}</div>` : ''}</div><div id="out" style="margin-top:14px"></div>`
  const out = $('#out')
  if (!all.length) {
    const repos = await server('repos'), failed = repos.filter((r) => r.failed)
    if (live()) out.innerHTML = `<div class="empty"><p>${failed.length ? `Suwayomi could not load ${failed.length === 1 ? 'your repository' : `${failed.length} of your repositories`}, so there are no extensions.` : repos.length ? 'Your repository has no extensions, or it can not be reached right now.' : 'There are no extensions, because no repository has been added.'}</p><a class="btn pri" href="#browse/repos">Repositories</a></div>`
    return
  }
  const row = (x) => `<div class="src">${sourceRow(x, `${LANG(x.lang)}, ${x.version}${x.old ? ', no longer in its repository' : ''}`, x.installed ? `${x.update ? `<button class="btn pri" data-x="update" data-id="${esc(x.id)}">Update</button>` : ''}<button class="btn" data-x="uninstall" data-id="${esc(x.id)}">Remove</button>` : `<button class="btn" data-x="install" data-id="${esc(x.id)}">Install</button>`)}</div>`
  const draw = () => {
    const word = extensionFilter.trim().toLowerCase(), sorted = all.filter((x) => x.name.toLowerCase().includes(word)).sort((a, b) => collator.compare(a.name, b.name))
    const have = sorted.filter((x) => x.installed), rest = sorted.filter((x) => !x.installed && shownHere(x))
    out.innerHTML = `${have.length ? `<section><h2>Installed</h2>${have.map(row).join('')}</section>` : ''}<section><h2>Available (${rest.length})</h2>${rest.slice(0, 150).map(row).join('') || '<p class="pad mute" style="padding-top:8px">None for this language or name.</p>'}${rest.length > 150 ? '<p class="pad mute">Type a name above to see the others.</p>' : ''}</section>`
  }
  draw(); wirePicker(draw); $('#filter').oninput = (e) => { extensionFilter = e.target.value; draw() }
  out.onclick = async (e) => {
    const b = e.target.closest('[data-x]'); if (!b) return
    const action = b.dataset.x, x = all.find((y) => y.id === b.dataset.id); b.disabled = true; b.textContent = { install: 'Installing', update: 'Updating', uninstall: 'Removing' }[action]
    try { await server('changeExtension', x.id, action); x.installed = action !== 'uninstall'; x.update = false; toast(`${x.name} ${{ install: 'installed', update: 'updated', uninstall: 'removed' }[action]}`) } catch (y) { toast(y.message) }
    if (live()) { const top = view.scrollTop; draw(); view.scrollTop = top }
  }
}
async function reposPage(live) {
  const all = await server('repos')
  if (!live()) return
  view.innerHTML = `<div class="pad stack" style="max-width:760px">${browseHead('repos')}<p>Riwaq comes without repositories. Repositories and their extensions are made by other people, so only add ones you trust.</p><form class="row"><input name="url" class="grow" placeholder="https://" aria-label="Repository address" required><button class="btn pri">Add</button></form><p id="err" role="alert"></p><ul class="list">${all.map((r, i) => `<li><span class="grow" style="padding:12px 4px;overflow-wrap:anywhere"><b>${esc(r.name)}</b><small>${esc(r.url)}</small></span>${r.failed ? `<button class="btn" data-retry="${i}">Try again</button>` : ''}<button class="btn" data-rm="${i}">Remove</button></li>`).join('')}</ul></div>`
  view.querySelectorAll('[data-retry]').forEach((b) => { b.onclick = () => { $('form', view).url.value = all[+b.dataset.retry].url; $('form', view).requestSubmit() } })
  $('form', view).onsubmit = async (e) => { e.preventDefault(); const b = $('form button', view); b.disabled = true; $('#err').textContent = 'Loading the repository'; try { const r = await server('addRepo', e.target.url.value.trim()); toast(`${r.name} added`); if (live()) location.hash = 'browse/extensions' } catch (x) { b.disabled = false; $('#err').textContent = `This repository could not be loaded, so nothing was added. ${x.message}` } }
  view.querySelectorAll('[data-rm]').forEach((b) => { b.onclick = async () => { b.disabled = true; try { await server('removeRepo', all[+b.dataset.rm].url); if (live()) route() } catch (x) { b.disabled = false; toast(x.message) } } })
}
function connectForm(problem) {
  view.innerHTML = `<form class="empty"><h1>${problem === 'NOT_INSTALLED' ? 'Install Suwayomi first' : 'Connect to Suwayomi'}</h1><p>Riwaq uses Suwayomi, a free program, to run manga extensions. Install it once, then Riwaq starts it by itself and you read everything here.</p><div class="row"><button type="button" class="btn" data-url="https://github.com/Suwayomi/Suwayomi-Server/releases/latest">Get Suwayomi</button><button type="button" class="btn" data-act="again">I installed it</button></div><label style="width:100%">Address<input name="url" value="http://127.0.0.1:4567" required></label><label style="width:100%">User name, only if you set one<input name="user" autocomplete="off"></label><label style="width:100%">Password, only if you set one<input name="pass" type="password" autocomplete="off"></label><p id="err" role="alert">${esc(problem === 'NOT_INSTALLED' ? '' : problem)}</p><button class="btn pri">Connect</button></form>`
  $('form', view).onsubmit = async (e) => {
    e.preventDefault(); const f = e.target, b = $('button', f); b.disabled = true; $('#err').textContent = ''
    const r = await riwaq.connect(f.url.value, f.user.value, f.pass.value)
    if (r.error) { b.disabled = false; $('#err').textContent = r.error; return }
    saved.server = r.data; if (/^#(server|browse|source)/.test(location.hash)) route()
  }
}
pages.manga = (live, name) => libraryPage('manga', 'manga', live, name)
pages.videos = (live, name) => libraryPage('anime', 'videos', live, name)
function linker(kind, name) {
  dlg.innerHTML = `<div class="stack"><h2>Link to AniList</h2><form class="row"><input name="q" class="grow" value="${esc(name)}" aria-label="Title"><button class="btn pri">Find</button></form><ul class="list"></ul><div class="row"><button class="btn" id="un">Remove link</button><button class="btn" id="cl">Close</button></div></div>`
  const f = $('form', dlg), ul = $('ul', dlg), set = (v) => { saved.links[`${kind}:${name}`] = v; keep('links'); dlg.close(); route() }
  $('#cl').onclick = () => dlg.close(); $('#un').onclick = () => set(null)
  f.onsubmit = async (e) => { e?.preventDefault(); ul.innerHTML = '<li>Searching</li>'; try { const r = (await browse({ p: 1, t: mediaType(kind), s: f.q.value.trim() || undefined, o: ['SEARCH_MATCH'] })).Page.media.slice(0, 12); ul.innerHTML = r.map((m, i) => `<li><button class="go" data-i="${i}">${esc(m.title.userPreferred)}<small>${esc([m.format?.replace(/_/g, ' ').toLowerCase(), total(m)].filter(Boolean).join(', '))}</small></button></li>`).join('') || '<li>Nothing found.</li>'; ul.querySelectorAll('button').forEach((b) => { const m = r[+b.dataset.i]; b.onclick = () => set({ id: m.id, title: m.title.userPreferred, cover: m.coverImage.large }) }) } catch (x) { ul.innerHTML = `<li>${esc(x.message)}</li>` } }
  dlg.showModal(); f.onsubmit()
}
pages.settings = async () => {
  view.innerHTML = `<div class="pad stack" style="max-width:620px"><h1>Settings</h1><h2>AniList</h2>${me ? `<p>Logged in as <b>${esc(me.name)}</b></p><div><button class="btn" id="out">Log out</button></div>` : '<div><button class="btn pri" data-act="login">Log in with AniList</button></div>'}<h2>Folders</h2>${['manga', 'anime'].map((k) => `<div class="row"><span class="grow"><b>${COPY[k].title}</b><br><span class="mute">${esc(saved.folders[k] || 'Not chosen yet')}</span></span><button class="btn" data-folder="${k}">Choose</button></div>`).join('')}<h2>Suwayomi</h2>${saved.server ? `<div class="row"><span class="grow">Connected to <b>${esc(saved.server.url)}</b></span><button class="btn" id="unserver">Disconnect</button></div>` : '<div><a class="btn" href="#server">Set up</a></div>'}<h2>Backup</h2><p class="mute">Saves your reading progress, AniList links and settings on this computer. It does not contain your logins or your files.</p><div class="row"><button class="btn" id="bk">Save a backup</button><button class="btn" id="rs">Restore a backup</button></div><h2>Reading</h2><label>Default page style<select id="mode"><option value="rtl">Right to left</option><option value="ltr">Left to right</option><option value="strip">Vertical scroll</option></select></label><h2>About</h2><p class="mute">Riwaq ${esc(saved.version)} for Windows. Updates download on their own, and alerts for new episodes come while Riwaq is open.</p></div>`
  $('#mode').value = saved.settings.mode ?? 'rtl'; $('#mode').onchange = (e) => { saved.settings.mode = e.target.value; keep('settings') }
  if ($('#unserver')) $('#unserver').onclick = async () => { await riwaq.disconnect(); saved.server = null; route() }
  $('#bk').onclick = async () => { const r = await riwaq.exportBackup(); if (r.error) toast(r.error); else if (r.data) toast('Backup saved') }
  $('#rs').onclick = () => {
    dlg.innerHTML = '<div class="stack"><h2>Restore a backup?</h2><p>It replaces the progress, links and settings that are in Riwaq on this computer now. Your AniList account does not change.</p><div class="row"><button class="btn pri">Choose a file</button><button class="btn">Cancel</button></div></div>'
    const [yes, no] = dlg.querySelectorAll('button'); no.onclick = () => dlg.close()
    yes.onclick = async () => { dlg.close(); const r = await riwaq.importBackup(); if (r.error) toast(r.error); else if (r.data) location.reload() }
    dlg.showModal()
  }
  if ($('#out')) $('#out').onclick = async () => { await riwaq.logout(); await setLogin(false) }
  view.querySelectorAll('[data-folder]').forEach((b) => { b.onclick = async () => { saved.folders[b.dataset.folder] = await riwaq.pickFolder(b.dataset.folder); delete scans[b.dataset.folder]; route() } })
}

/* ---------- full window: reader and player ---------- */
let close = null
function openStage(html, title, onKey, onClose) {
  close?.(true); stage.hidden = false; stage.className = ''
  stage.innerHTML = `${html}<div class="tools"><button class="btn" id="x">Back</button><b>${esc(title)}</b><span id="extra" class="row"></span><button class="btn" id="fs">Full screen</button></div>`
  let timer, full = false
  const wake = () => { stage.classList.remove('clean'); clearTimeout(timer); timer = setTimeout(() => { if (!stage.querySelector('.tools:hover,.tools :focus-visible')) stage.classList.add('clean') }, 2600) }
  const screen = (on) => { full = on; riwaq.fullscreen(on) }
  const key = (e) => { if (dlg.open || /INPUT|SELECT/.test(e.target.tagName)) return; if (e.key === 'Escape') full ? screen(false) : close(); else if (e.key === 'f') screen(!full); else onKey?.(e) }
  stage.onmousemove = wake; addEventListener('keydown', key); wake()
  close = (replaced) => { close = null; clearTimeout(timer); removeEventListener('keydown', key); stage.onmousemove = null; onClose?.(); stage.innerHTML = ''; stage.hidden = true; if (!replaced) { if (full) riwaq.fullscreen(false); const y = view.scrollTop; if (/^#(manga|videos|server)/.test(location.hash)) route().then(() => { view.scrollTop = y }) } }
  $('#x').onclick = () => close(); $('#fs').onclick = (e) => { e.currentTarget.blur(); screen(!full) }
}
function playOfficial(url, title, ask) {
  openStage(`<iframe src="${esc(embed(url))}" allow="autoplay; encrypted-media; fullscreen" allowfullscreen></iframe>`, title, null, ask ? () => setTimeout(ask) : null)
  $('#extra').innerHTML = '<button class="btn">Open in YouTube</button>'; $('#extra button').onclick = () => riwaq.openUrl(url)
}
const clock = (s) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`
/** Chromium only reads WebVTT, so other subtitle files are converted. */
function toVtt(text, name) {
  if (/\.vtt$/i.test(name)) return text
  if (/\.srt$/i.test(name)) return 'WEBVTT\n\n' + text.replace(/\r/g, '').replace(/(\d+:\d\d:\d\d),(\d{3})/g, '$1.$2')
  const time = (t) => { const [h, m, s] = t.trim().split(':'); return `${h.padStart(2, '0')}:${m}:${s.padEnd(5, '0')}0` }
  return 'WEBVTT\n\n' + text.replace(/\r/g, '').split('\n').filter((l) => l.startsWith('Dialogue:')).map((l) => { const p = l.slice(9).split(','); return { a: time(p[1]), b: time(p[2]), t: p.slice(9).join(',').replace(/\{[^}]*}/g, '').replace(/\\N/gi, '\n').replace(/\\h/g, ' ').replace(/&/g, '&amp;').replace(/</g, '&lt;') } }).sort((x, y) => (x.a < y.a ? -1 : 1)).map((c) => `${c.a} --> ${c.b}\n${c.t}\n`).join('\n')
}
async function playVideo(series, item) {
  const next = following(series, item), old = mark('anime', item.key)
  remember(series, item)
  let v, done = false, last = 0
  const store = () => { if (!v?.duration || done) return; if (v.currentTime / v.duration >= 0.92) { done = true; finished(series, item) } else if (v.currentTime > 5) setMark('anime', item.key, { at: v.currentTime, done: old.done, label: `At ${clock(v.currentTime)} of ${clock(v.duration)}` }) }
  openStage('<video controls autoplay></video>', `${series.name}, ${item.name}`, (e) => {
    const step = { ArrowLeft: -10, ArrowRight: 10 }[e.key]
    if (step) { e.preventDefault(); v.currentTime += step } else if (e.key === ' ' && e.target !== v) { e.preventDefault(); v.paused ? v.play() : v.pause() } else if (e.key === 'n' && next) playVideo(series, next)
  }, () => { store(); v.removeAttribute('src'); v.load() })
  v = $('video', stage)
  $('#extra').innerHTML = `<select aria-label="Speed">${[0.75, 1, 1.25, 1.5, 2].map((s) => `<option value="${s}"${s === 1 ? ' selected' : ''}>${s}x</option>`).join('')}</select><button class="btn" id="skip">Skip 85 s</button><button class="btn" id="ext">Other player</button>${next ? '<button class="btn" id="nx">Next episode</button>' : ''}`
  $('#extra select').onchange = (e) => { v.playbackRate = +e.target.value; e.target.blur() }; $('#skip').onclick = (e) => { v.currentTime += 85; e.currentTarget.blur() }
  $('#ext').onclick = () => { v.pause(); riwaq.openFile(item.key) }; if (next) $('#nx').onclick = () => playVideo(series, next)
  v.onloadedmetadata = () => { if (old.at) v.currentTime = old.at }
  v.ontimeupdate = () => { if (Math.abs(v.currentTime - last) > 5) { last = v.currentTime; store() } }
  v.onended = () => { store(); next ? playVideo(series, next) : close?.() }
  v.onerror = () => { if (!v.getAttribute('src')) return; toast('Riwaq can not play this format.', 'Open in another player', () => riwaq.openFile(item.key)) }
  v.src = fileUrl('anime', item.key)
  for (const [i, sub] of item.subtitles.entries()) try {
    const text = toVtt(await (await fetch(fileUrl('anime', sub))).text(), sub), t = document.createElement('track')
    if (!v.isConnected) return
    t.kind = 'subtitles'; t.label = sub.split('/').pop(); t.src = URL.createObjectURL(new Blob([text], { type: 'text/vtt' })); t.default = i === 0; v.append(t)
  } catch { /* the video plays without this subtitle */ }
}
const PICTURE = /\.(jpe?g|png|webp|gif|avif)$/i
async function read(series, item) {
  const next = following(series, item), urls = new Map()
  let load, names, pdf
  try {
    if (item.type === 'images') names = item.pages
    else if (item.type === 'server') names = await server('pages', item.id)
    else if (item.type === 'pdf') {
      const lib = await import('/pdfjs/build/pdf.min.mjs')
      lib.GlobalWorkerOptions.workerSrc = '/pdfjs/build/pdf.worker.min.mjs'
      const at = (folder) => `${location.origin === 'null' ? 'app://riwaq' : location.origin}/pdfjs/${folder}/`
      pdf = await lib.getDocument({ data: await (await fetch(fileUrl('manga', item.key))).arrayBuffer(), cMapUrl: at('cmaps'), standardFontDataUrl: at('standard_fonts'), wasmUrl: at('wasm'), iccUrl: at('iccs') }).promise
      names = Array.from({ length: pdf.numPages }, (_, i) => i + 1)
      load = async (number) => {
        const p = await pdf.getPage(number), size = p.getViewport({ scale: 1 }), viewport = p.getViewport({ scale: Math.min(1800 / size.width, 2600 / size.height) }), canvas = document.createElement('canvas')
        canvas.width = viewport.width; canvas.height = viewport.height
        await p.render({ canvas, viewport }).promise
        return new Promise((ok) => canvas.toBlob(ok, 'image/jpeg', 0.92))
      }
    } else {
      const files = new Map(), data = await (await fetch(fileUrl('manga', item.key))).arrayBuffer(), head = new Uint8Array(data, 0, Math.min(4, data.byteLength))
      // The ending of the name is often wrong, so the content decides
      if (head[0] === 0x52 && head[1] === 0x61) {
        const r = await riwaq.unrar(item.key); if (r.error) throw new Error(r.error)
        for (const f of r.data) files.set(f.name, async () => new Blob([f.data]))
      } else for (const f of Object.values((await JSZip.loadAsync(data)).files)) if (!f.dir) files.set(f.name, () => f.async('blob'))
      names = [...files.keys()].filter((name) => PICTURE.test(name) && !/(^|\/)(__MACOSX|\.)/.test(name)).sort(collator.compare)
      load = (name) => files.get(name)()
    }
    if (!names.length) throw new Error('empty')
  } catch (e) { console.warn(e); toast(item.type === 'server' ? (e.message === 'empty' ? 'Suwayomi found no pages for this chapter.' : e.message) : 'This file could not be opened.'); return }
  const url = (i) => { if (!urls.has(i)) urls.set(i, load ? Promise.resolve(load(names[i])).then((b) => URL.createObjectURL(b)) : Promise.resolve(item.type === 'server' ? names[i] : fileUrl('manga', names[i]))); return urls.get(i) }
  const drop = (i) => { const u = urls.get(i); urls.delete(i); if (load) u?.then((x) => URL.revokeObjectURL(x), () => {}) }
  remember(series, item)
  const n = names.length, old = { ...getMark(series, item) }, mk = `mode:${series.name}`
  let page = Math.min(old.done ? 0 : old.at ?? 0, n - 1), done = false, ended = false, watcher, P, mode = saved.settings[mk] ?? saved.settings.mode ?? 'rtl', two = saved.settings.two ?? false
  const note = (i) => { page = i; $('#pn').textContent = `${i + 1} / ${n}`; if (i >= n - (two && mode !== 'strip' ? 2 : 1)) { if (!done) { done = true; finished(series, item) } } else if (!done) putMark(series, item, { at: i, done: old.done, label: `At page ${i + 1} of ${n}` }) }
  const end = `<div class="end"><h2>${esc(item.name)} finished</h2>${next ? `<button class="btn pri" data-next>Read ${esc(next.name)}</button>` : '<p>That was the last file here.</p>'}</div>`, wire = () => { const b = $('[data-next]', P); if (b) b.onclick = () => read(series, next) }
  const show = async (i) => {
    if (i < 0) return
    if (i >= n) { ended = true; P.innerHTML = end; wire(); return }
    ended = false; note(i)
    const want = two && i + 1 < n ? [i, i + 1] : [i], got = await Promise.all(want.map(url))
    if (page !== i || ended || !P.isConnected) return
    if (two && mode === 'rtl') got.reverse()
    P.replaceChildren(...got.map((u) => { const im = new Image(); im.src = u; im.alt = ''; return im }))
    for (const k of [...urls.keys()]) if (Math.abs(k - i) > 5) drop(k)
    for (let k = i + 1; k < Math.min(n, i + 4); k++) url(k).then((u) => { new Image().src = u })
  }
  const move = (d) => (ended ? d < 0 && show(Math.max(0, n - (two ? 2 : 1))) : show(Math.max(d < 0 && page === 0 ? -1 : 0, page + d * (two ? 2 : 1))))
  const layout = () => {
    watcher?.disconnect(); P.className = mode === 'strip' ? 'strip' : two ? 'two' : ''; $('#two').hidden = mode === 'strip'
    if (mode !== 'strip') { show(page); return }
    const start = page
    P.innerHTML = names.map((_, i) => `<img data-i="${i}" alt="">`).join('') + end; wire()
    watcher = new IntersectionObserver((es) => { for (const e of es) { const i = +e.target.dataset.i; if (e.isIntersecting && !e.target.src) url(i).then((u) => { e.target.src = u }) } }, { root: P, rootMargin: '150% 0px' })
    const all = [...P.querySelectorAll('[data-i]')]; all.forEach((x) => watcher.observe(x)); all[start].scrollIntoView()
    P.onscroll = () => { if (mode !== 'strip') return; const mid = innerHeight / 2, k = P.scrollTop + P.clientHeight >= P.scrollHeight - 40 ? n - 1 : all.findIndex((x) => { const r = x.getBoundingClientRect(); return r.top <= mid && r.bottom > mid }); if (k >= 0 && k !== page) note(k) }
  }
  openStage('<div id="pages"></div>', `${series.name}, ${item.name}`, (e) => {
    if (e.key === 'n' && next) return read(series, next)
    if (mode === 'strip') { const d = { ArrowDown: 0.3, ArrowUp: -0.3, ' ': 0.85, PageDown: 0.9, PageUp: -0.9 }[e.key]; if (d) { e.preventDefault(); P.scrollBy({ top: innerHeight * d, behavior: 'smooth' }) } return }
    const f = mode === 'rtl' ? -1 : 1, d = { ArrowRight: f, ArrowLeft: -f, ArrowDown: 1, ArrowUp: -1, ' ': 1 }[e.key]; if (d) { e.preventDefault(); move(d) }
  }, () => { watcher?.disconnect(); [...urls.keys()].forEach(drop); pdf?.destroy?.() })
  P = $('#pages')
  $('#extra').innerHTML = `<span id="pn"></span><select id="pm" aria-label="Page style"><option value="rtl">Right to left</option><option value="ltr">Left to right</option><option value="strip">Vertical scroll</option></select><button class="btn" id="two" aria-pressed="${two}">Two pages</button><button class="btn" id="lt">Picture</button><div id="pic" class="stack" hidden><label>Brightness<input id="light" type="range" min="0.3" max="1.5" step="0.05"></label><label>Contrast<input id="contrast" type="range" min="0.5" max="2" step="0.05"></label><button class="btn" id="pr">Reset</button></div>${next ? '<button class="btn" id="nx">Next chapter</button>' : ''}`
  $('#pm').value = mode; $('#pm').onchange = (e) => { mode = saved.settings[mk] = e.target.value; keep('settings'); e.target.blur(); layout() }
  $('#two').onclick = (e) => { two = saved.settings.two = !two; keep('settings'); e.currentTarget.setAttribute('aria-pressed', two); e.currentTarget.blur(); layout() }
  if (next) $('#nx').onclick = () => read(series, next)
  P.onclick = (e) => { if (mode !== 'strip' && !e.target.closest('button')) move((e.clientX > innerWidth / 2) === (mode === 'ltr') ? 1 : -1) }
  const paint = () => { for (const k of ['light', 'contrast']) { const v = saved.settings[k] ?? 1; $('#' + k).value = v; P.style.setProperty('--' + k, v) } }
  for (const k of ['light', 'contrast']) { $('#' + k).oninput = (e) => { saved.settings[k] = +e.target.value; paint() }; $('#' + k).onchange = (e) => { keep('settings'); e.target.blur() } }
  $('#lt').onclick = (e) => { $('#pic').hidden = !$('#pic').hidden; e.currentTarget.blur() }; $('#pr').onclick = () => { saved.settings.light = saved.settings.contrast = 1; keep('settings'); paint() }; paint()
  let wheel = 0; P.onwheel = (e) => { if (mode === 'strip' || e.ctrlKey || Date.now() - wheel < 250 || Math.abs(e.deltaY) < 10) return; wheel = Date.now(); move(e.deltaY > 0 ? 1 : -1) }
  layout()
}

/* ---------- start ---------- */
async function route() {
  clearInterval(heroTimer); if (close) close(true); if (dlg.open) dlg.close()
  const [name, ...rest] = (location.hash.slice(1) || 'home').split('/'), arg = rest.length ? decodeURIComponent(rest.join('/')) : undefined, n = ++turn, live = () => n === turn
  const page = pages[name] ? name : 'home', current = page === 'source' ? 'browse' : page
  if (!arg) startNext = false
  if (!['browse', 'source'].includes(page) && !(page === 'server' && arg)) wanted = null
  $('#nav').innerHTML = Object.entries(NAV).map(([k, v]) => `<a href="#${k}"${k === current ? ' aria-current="page"' : ''}>${v}</a>`).join('')
  try { await pages[page](live, arg); if (live()) view.scrollTop = 0 } catch (e) { console.error(e); if (live()) view.innerHTML = fail(e.message) }
}
addEventListener('hashchange', route)
document.addEventListener('click', (e) => {
  const u = e.target.closest('[data-url]'), b = e.target.closest('[data-act]')
  const r = e.target.closest('[data-resume]')
  if (r) resume(r.dataset.resume)
  if (u) riwaq.openUrl(u.dataset.url)
  if (b) ({ again: route, login: () => { riwaq.login(); toast('Approve Riwaq in your browser, then come back here.') }, manga: () => setAnime(false), anime: () => setAnime(true) })[b.dataset.act]?.()
})
function setAnime(v) { anime = saved.settings.anime = v; keep('settings'); route() }
// Coming back to the window shows what was read on the phone
addEventListener('focus', () => { if (me && stage.hidden && !dlg.open && /^(#home)?$/.test(location.hash) && view.scrollTop < 5 && Date.now() - (listTimes[type()] ?? Infinity) > 60_000) route() })
async function setLogin(on) {
  me = null; delete lists.ANIME; delete lists.MANGA
  if (on) try { me = (await gql('{Viewer{id name avatar{large}}}')).Viewer; saved.settings.me = me; keep('settings') } catch (e) { if (e instanceof Offline) me = saved.settings.me ?? null; toast(e.message) }
  $('#side').innerHTML = me ? `<a class="row" href="#profile" style="text-decoration:none;color:inherit">${https(me.avatar?.large) ? `<img src="${esc(me.avatar.large)}" alt="">` : ''}<b>${esc(me.name)}</b></a>` : ''
  await route(); sendPending()
}
riwaq.onLogin(({ loggedIn }) => setLogin(loggedIn))
riwaq.onOpenMedia((id) => { location.hash = `media/${+id}` })
riwaq.onUpdate((version) => toast(`Riwaq ${version} is ready`, 'Restart and update', () => riwaq.installUpdate()))
riwaq.load().then((s) => { saved = s; anime = !!s.settings.anime; return setLogin(s.loggedIn) })
}
