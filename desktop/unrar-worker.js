'use strict'
// Runs outside the main process loop, so the window stays smooth while a CBR file opens.
const { parentPort, workerData } = require('node:worker_threads')
const fs = require('node:fs')
const { createExtractorFromData } = require('node-unrar-js')

const PICTURE = /\.(jpe?g|png|webp|gif|avif)$/i
;(async () => {
  const file = fs.readFileSync(workerData)
  const extractor = await createExtractorFromData({ data: file.buffer.slice(file.byteOffset, file.byteOffset + file.byteLength) })
  const pages = []
  for (const { fileHeader, extraction } of extractor.extract({ files: (h) => !h.flags.directory && PICTURE.test(h.name) }).files) {
    if (extraction) pages.push({ name: fileHeader.name.replace(/\\/g, '/'), data: extraction })
  }
  parentPort.postMessage(pages)
})()
