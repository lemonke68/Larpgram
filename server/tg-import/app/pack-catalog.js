const fs = require('node:fs/promises')
const path = require('node:path')
const { randomUUID } = require('node:crypto')

const DAY = 24 * 60 * 60 * 1000
const PACK_NAME_RE = /^[a-z0-9_]{1,64}$/i
const FILE_ID_RE = /^[a-z0-9_-]{1,64}$/i

class PackCatalog {
  constructor({ directory, fetchPack, download, now = Date.now, onError = console.error }) {
    Object.assign(this, { directory, fetchPack, download, now, onError })
    this.inFlight = new Map()
    this.checking = false
  }

  async read(name) {
    try {
      return JSON.parse(await fs.readFile(path.join(this.directory, name + '.json'), 'utf8'))
    } catch (error) {
      if (error.code !== 'ENOENT') throw error
      return null
    }
  }

  async get(name, { refresh = false } = {}) {
    if (!PACK_NAME_RE.test(name)) throw new TypeError('Invalid pack name')
    name = name.toLowerCase()
    if (!refresh) {
      const saved = await this.read(name)
      if (saved) return saved.pack
    }
    if (this.inFlight.has(name)) return this.inFlight.get(name)
    const request = this.update(name)
    this.inFlight.set(name, request)
    try {
      return await request
    } finally {
      this.inFlight.delete(name)
    }
  }

  async update(name) {
    const saved = await this.read(name)
    const upstream = await this.fetchPack(name)
    if (!upstream.stickers.length) {
      if (saved) return saved.pack
      return upstream
    }
    if (saved && upstream.kind !== saved.pack.kind) throw new Error('Telegram pack type changed')
    const images = new Map(saved?.pack.stickers.map(sticker => [sticker.fileUniqueId, sticker]))
    if (!saved || upstream.total > saved.upstreamTotal) {
      const added = upstream.stickers.filter(sticker => !images.has(sticker.fileUniqueId))
      if (saved) {
        // Publish only after all new files are ready. Keep the previous manifest on failure.
        for (const sticker of added) await this.download(sticker)
      }
      for (const sticker of added) images.set(sticker.fileUniqueId, sticker)
    }
    for (const sticker of upstream.stickers) {
      if (images.has(sticker.fileUniqueId)) images.set(sticker.fileUniqueId, sticker)
    }
    const pack = { ...upstream, stickers: [...images.values()] }
    pack.total = pack.stickers.length
    const record = { checkedAt: this.now(), upstreamTotal: upstream.total, pack }
    await fs.mkdir(this.directory, { recursive: true })
    const destination = path.join(this.directory, name + '.json')
    const temporary = destination + '.' + randomUUID()
    try {
      await fs.writeFile(temporary, JSON.stringify(record))
      await fs.rename(temporary, destination)
    } finally {
      await fs.rm(temporary, { force: true })
    }
    return pack
  }

  async refreshDue() {
    if (this.checking) return
    this.checking = true
    try {
      const files = await fs.readdir(this.directory).catch(error => {
        if (error.code === 'ENOENT') return []
        throw error
      })
      for (const file of files) {
        if (!file.endsWith('.json')) continue
        const name = file.slice(0, -5)
        if (!PACK_NAME_RE.test(name)) continue
        try {
          const record = await this.read(name)
          if (record && this.now() - record.checkedAt >= DAY) await this.get(name, { refresh: true })
        } catch (error) {
          this.onError('Telegram pack refresh failed:', name, error.message)
        }
      }
    } finally {
      this.checking = false
    }
  }
}

module.exports = { PackCatalog, PACK_NAME_RE, FILE_ID_RE }
