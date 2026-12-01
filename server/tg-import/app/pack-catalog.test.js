const assert = require('node:assert/strict')
const fs = require('node:fs/promises')
const os = require('node:os')
const path = require('node:path')
const { test } = require('node:test')
const { PackCatalog } = require('./pack-catalog')

const DAY = 24 * 60 * 60 * 1000
const fixture = (...ids) => ({
  slug: 'tg-TestPack',
  kind: 'sticker',
  title: 'Test Pack',
  total: ids.length,
  stickers: ids.map(fileUniqueId => ({ fileUniqueId })),
})

test('refreshes registered packs daily, trying only new files and keeping stable IDs', async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), 'telegram-packs-'))
  t.after(() => fs.rm(directory, { recursive: true, force: true }))
  const downloads = []
  let time = 0
  let upstream = fixture('a', 'b')
  let fetches = 0
  const options = {
    directory,
    fetchPack: async () => { fetches += 1; return upstream },
    download: async sticker => downloads.push(sticker.fileUniqueId),
    now: () => time,
  }
  const catalog = new PackCatalog(options)
  await Promise.all([catalog.get('TestPack'), catalog.get('testpack')])
  assert.equal(fetches, 1)

  upstream = fixture('b', 'c', 'd')
  time = DAY - 1
  await catalog.refreshDue()
  assert.equal(fetches, 1)

  time = DAY
  const restarted = new PackCatalog(options)
  await restarted.refreshDue()
  assert.deepEqual(downloads, ['c', 'd'])
  assert.deepEqual(await restarted.get('TestPack'), fixture('a', 'b', 'c', 'd'))
  assert.equal(fetches, 2)

  upstream = fixture('b')
  time += DAY
  await restarted.refreshDue()
  assert.deepEqual(await restarted.get('TestPack'), fixture('a', 'b', 'c', 'd'))
  assert.deepEqual(downloads, ['c', 'd'])
})

test('leaves the previous manifest readable and retries growth when a download fails', async t => {
  const directory = await fs.mkdtemp(path.join(os.tmpdir(), 'telegram-packs-'))
  t.after(() => fs.rm(directory, { recursive: true, force: true }))
  let time = 0
  let upstream = fixture('a')
  let fail = true
  const errors = []
  const catalog = new PackCatalog({
    directory,
    fetchPack: async () => upstream,
    download: async () => { if (fail) throw new Error('fixture unavailable') },
    now: () => time,
    onError: (...message) => errors.push(message),
  })
  await catalog.get('TestPack')
  time = DAY
  upstream = fixture('a', 'b')
  await catalog.refreshDue()
  assert.equal(errors.length, 1)
  assert.deepEqual(await catalog.get('TestPack'), fixture('a'))
  fail = false
  await catalog.refreshDue()
  assert.deepEqual(await catalog.get('TestPack'), fixture('a', 'b'))
})
