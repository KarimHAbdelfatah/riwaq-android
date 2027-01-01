'use strict'
// Talks to a Suwayomi server that the user runs. Riwaq only shows what is already in its library.

/** Base address such as "http://127.0.0.1:4567", or null if the text is not a web address. */
function cleanAddress(text) {
  const value = String(text ?? '').trim()
  try {
    const url = new URL(/^[a-z][a-z\d+.-]*:\/\//i.test(value) ? value : `http://${value}`)
    if (!/^https?:$/.test(url.protocol) || url.username || url.password) return null
    return url.origin + url.pathname.replace(/\/+$/, '')
  } catch {
    return null
  }
}

/** Only covers, pages and icons, so the window can not reach the rest of the server. */
const isPicture = (path) => /^\/api\/v1\/(manga\/\d+\/(thumbnail|chapter\/\d+\/page\/\d+)|extension\/icon\/\w[\w.-]*)(\?[\w=&.%-]*)?$/.test(path)
const local = (path) => (isPicture(path ?? '') ? `/server${path}` : null)

function createClient({ url, user, pass }, fetch) {
  const headers = user ? { Authorization: 'Basic ' + Buffer.from(`${user}:${pass ?? ''}`).toString('base64') } : {}

  async function ask(query, variables) {
    let response
    try {
      response = await fetch(`${url}/api/graphql`, {
        method: 'POST',
        headers: { ...headers, 'Content-Type': 'application/json', Accept: 'application/json' },
        body: JSON.stringify({ query, variables }),
        signal: AbortSignal.timeout(60_000), // a source can take a while to list its chapters
      })
    } catch {
      throw Object.assign(new Error('Could not reach Suwayomi. Check that it is running and that the address is right.'), { unreachable: true })
    }
    const body = response.status === 401 ? null : await response.json().catch(() => null)
    const message = body?.errors?.[0]?.message
    if (response.status === 401 || /unauthori[sz]ed/i.test(message ?? '')) {
      throw new Error('Suwayomi did not accept the login. Riwaq works with no login or with "Basic Auth" in the Suwayomi settings.')
    }
    if (message) throw new Error(`Suwayomi: ${message}`)
    if (!body?.data) throw new Error('This address did not answer like Suwayomi.')
    return body.data
  }

  const MANGA = 'id title thumbnailUrl unreadCount inLibrary'
  const EXTENSION = 'pkgName name lang versionName iconUrl contentWarning isInstalled hasUpdate isObsolete'
  const CHAPTERS = 'chapters{nodes{id name chapterNumber sourceOrder isRead lastPageRead pageCount}}'
  const manga = (m) => ({ id: m.id, name: m.title, cover: local(m.thumbnailUrl), unread: m.unreadCount, saved: m.inLibrary })
  const extension = (e) => ({ id: e.pkgName, name: e.name, lang: e.lang, version: e.versionName, icon: local(e.iconUrl), adult: e.contentWarning === 'NSFW', installed: e.isInstalled, update: e.hasUpdate, old: e.isObsolete })
  const repo = (r) => ({ name: r.name, url: r.indexUrl })

  return {
    // Reads the library, because that is what fails when a login is needed
    check: async () => (await ask('{aboutServer{version} mangas(condition:{inLibrary:true},first:1){totalCount}}')).aboutServer.version,

    library: async () => (await ask(`{mangas(condition:{inLibrary:true}){nodes{${MANGA}}}}`)).mangas.nodes.map(manga),

    async series(id) {
      const m = (await ask(`query($id:Int!){manga(id:$id){${MANGA} author description genre source{displayName} ${CHAPTERS} trackRecords{nodes{trackerId remoteId}}}}`, { id })).manga
      return {
        ...manga(m), author: m.author, description: m.description, genres: m.genre, source: m.source?.displayName ?? null,
        // Tracker 2 is AniList
        anilist: Number(m.trackRecords.nodes.find((r) => r.trackerId === 2)?.remoteId) || null,
        items: m.chapters.nodes.sort((a, b) => a.sourceOrder - b.sourceOrder).map((c) => ({
          key: String(c.id), id: c.id, type: 'server', name: c.name, number: c.chapterNumber >= 0 ? c.chapterNumber : null,
          done: c.isRead, at: c.lastPageRead, count: c.pageCount, subtitles: [],
        })),
      }
    },

    refresh: async (id) => { await ask('mutation($id:Int!){fetchManga(input:{id:$id}){manga{id}} fetchChapters(input:{mangaId:$id}){chapters{id}}}', { id }) },

    pages: async (id) => (await ask('mutation($id:Int!){fetchChapterPages(input:{chapterId:$id}){pages}}', { id })).fetchChapterPages.pages.map(local).filter(Boolean),

    save: async (id, done, page) => {
      await ask('mutation($id:Int!,$patch:UpdateChapterPatchInput!){updateChapter(input:{id:$id,patch:$patch}){chapter{id}}}', { id, patch: { isRead: !!done, lastPageRead: page | 0 } })
    },

    markRead: async (ids) => { await ask('mutation($ids:[Int!]!){updateChapters(input:{ids:$ids,patch:{isRead:true}}){chapters{id}}}', { ids }) },

    setLibrary: async (id, saved) => { await ask('mutation($id:Int!,$saved:Boolean!){updateManga(input:{id:$id,patch:{inLibrary:$saved}}){manga{id}}}', { id, saved: !!saved }) },

    // Source 0 is the folder of Suwayomi itself. Riwaq has its own page for files.
    sources: async () => (await ask('{sources{nodes{id name lang displayName iconUrl contentWarning supportsLatest}}}')).sources.nodes.filter((s) => s.id !== '0')
      .map((s) => ({ id: s.id, name: s.name, lang: s.lang, title: s.displayName, icon: local(s.iconUrl), adult: s.contentWarning === 'NSFW', latest: s.supportsLatest })),

    async browse(source, type, page, query) {
      const r = (await ask(`mutation($input:FetchSourceMangaInput!){fetchSourceManga(input:$input){hasNextPage mangas{${MANGA}}}}`, { input: { source: String(source), type, page, ...(type === 'SEARCH' && { query }) } })).fetchSourceManga
      return { more: r.hasNextPage, manga: r.mangas.map(manga) }
    },

    extensions: async () => (await ask(`{extensions{nodes{${EXTENSION}}}}`)).extensions.nodes.map(extension),
    fetchExtensions: async () => (await ask(`mutation{fetchExtensions(input:{}){extensions{${EXTENSION}}}}`)).fetchExtensions.extensions.map(extension),
    changeExtension: async (id, action) => {
      if (!['install', 'update', 'uninstall'].includes(action)) throw new Error('Unknown action.')
      const { extension } = (await ask('mutation($id:String!,$patch:UpdateExtensionPatchInput!){updateExtension(input:{id:$id,patch:$patch}){extension{isInstalled hasUpdate}}}', { id, patch: { [action]: true } })).updateExtension
      // Suwayomi does not always report a failure. A removed one can be gone from its list.
      const worked = action === 'uninstall' ? !extension?.isInstalled : extension?.isInstalled && !(action === 'update' && extension.hasUpdate)
      if (!worked) throw new Error(`Suwayomi could not ${{ install: 'install', update: 'update', uninstall: 'remove' }[action]} this extension.`)
    },

    // Suwayomi keeps an address that it could not load in its settings, and says nothing about it
    async repos() {
      const wanted = await ask('{settings{extensionRepos}}').then((d) => d.settings.extensionRepos, () => [])
      const loaded = (await ask('{extensionStores{nodes{name indexUrl}}}')).extensionStores.nodes.map(repo), known = new Set(loaded.map((r) => r.url))
      return [...loaded, ...wanted.filter((url) => !known.has(url)).map((url) => ({ name: 'Could not be loaded', url, failed: true }))]
    },
    addRepo: async (address) => {
      if (!/^https:\/\/\S+$/i.test(address)) throw new Error('A repository address starts with https://')
      return repo((await ask('mutation($url:String!){addExtensionStore(input:{indexUrl:$url}){extensionStore{name indexUrl}}}', { url: address })).addExtensionStore.extensionStore)
    },
    removeRepo: async (address) => { await ask('mutation($url:String!){removeExtensionStore(input:{indexUrl:$url}){extensionStore{name}}}', { url: address }) },

    picture: (path) => (isPicture(path) ? fetch(url + path, { headers, signal: AbortSignal.timeout(90_000) }) : null),
  }
}

module.exports = { cleanAddress, createClient, isPicture }
