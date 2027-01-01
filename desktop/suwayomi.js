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

/** Only covers and pages, so the window can not reach the rest of the server. */
const isPicture = (path) => /^\/api\/v1\/manga\/\d+\/(thumbnail|chapter\/\d+\/page\/\d+)(\?[\w=&.%-]*)?$/.test(path)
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
      throw new Error('Could not reach Suwayomi. Check that it is running and that the address is right.')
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

  const MANGA = 'id title thumbnailUrl unreadCount'
  const CHAPTERS = 'chapters{nodes{id name chapterNumber sourceOrder isRead lastPageRead pageCount}}'
  const manga = (m) => ({ id: m.id, name: m.title, cover: local(m.thumbnailUrl), unread: m.unreadCount })

  return {
    // Reads the library, because that is what fails when a login is needed
    check: async () => (await ask('{aboutServer{version} mangas(condition:{inLibrary:true},first:1){totalCount}}')).aboutServer.version,

    library: async () => (await ask(`{mangas(condition:{inLibrary:true}){nodes{${MANGA}}}}`)).mangas.nodes.map(manga),

    async series(id) {
      const m = (await ask(`query($id:Int!){manga(id:$id){${MANGA} ${CHAPTERS} trackRecords{nodes{trackerId remoteId}}}}`, { id })).manga
      return {
        ...manga(m),
        // Tracker 2 is AniList
        anilist: Number(m.trackRecords.nodes.find((r) => r.trackerId === 2)?.remoteId) || null,
        items: m.chapters.nodes.sort((a, b) => a.sourceOrder - b.sourceOrder).map((c) => ({
          key: String(c.id), id: c.id, type: 'server', name: c.name, number: c.chapterNumber >= 0 ? c.chapterNumber : null,
          done: c.isRead, at: c.lastPageRead, count: c.pageCount, subtitles: [],
        })),
      }
    },

    refresh: async (id) => { await ask('mutation($id:Int!){fetchChapters(input:{mangaId:$id}){chapters{id}}}', { id }) },

    pages: async (id) => (await ask('mutation($id:Int!){fetchChapterPages(input:{chapterId:$id}){pages}}', { id })).fetchChapterPages.pages.map(local).filter(Boolean),

    save: async (id, done, page) => {
      await ask('mutation($id:Int!,$patch:UpdateChapterPatchInput!){updateChapter(input:{id:$id,patch:$patch}){chapter{id}}}', { id, patch: { isRead: !!done, lastPageRead: page | 0 } })
    },

    markRead: async (ids) => { await ask('mutation($ids:[Int!]!){updateChapters(input:{ids:$ids,patch:{isRead:true}}){chapters{id}}}', { ids }) },

    picture: (path) => (isPicture(path) ? fetch(url + path, { headers, signal: AbortSignal.timeout(90_000) }) : null),
  }
}

module.exports = { cleanAddress, createClient, isPicture }
