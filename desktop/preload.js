'use strict'
const { contextBridge, ipcRenderer } = require('electron')
const call = (channel) => (...args) => ipcRenderer.invoke(channel, ...args)
const on = (channel) => (listener) => { ipcRenderer.on(channel, (_event, value) => listener(value)) }

contextBridge.exposeInMainWorld('riwaq', {
  load: call('load'), save: call('save'),
  gql: call('gql'), login: call('login'), logout: call('logout'),
  pickFolder: call('pickFolder'), scan: call('scan'), openFile: call('openFile'),
  openUrl: call('openUrl'), installUpdate: call('installUpdate'), fullscreen: call('fullscreen'),
  unrar: call('unrar'), exportBackup: call('exportBackup'), importBackup: call('importBackup'),
  connect: call('connect'), startServer: call('startServer'), disconnect: call('disconnect'),
  server: Object.fromEntries(['library', 'series', 'refresh', 'pages', 'save', 'markRead', 'setLibrary', 'sources', 'browse', 'extensions', 'fetchExtensions', 'changeExtension', 'repos', 'addRepo', 'removeRepo'].map((name) => [name, call(`server:${name}`)])),
  onLogin: on('login'), onOpenMedia: on('openMedia'), onUpdate: on('update'),
})
