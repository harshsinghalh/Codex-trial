// SPDX-License-Identifier: EPL-2.0
import { spawn } from 'node:child_process'
import { once } from 'node:events'
import { createInterface } from 'node:readline'
import { readFileSync } from 'node:fs'
import { createRequire } from 'node:module'
import { setTimeout as sleep } from 'node:timers/promises'
import assert from 'node:assert/strict'
import { ref } from './reference.mjs'

const Y = createRequire(import.meta.url)('yjs')
const peers = 20, steps = 100, period = 100
const source = readFileSync(new URL('../golden/crdt/tiptap_complex_doc.bin', import.meta.url))
const ast = doc => JSON.parse(ref['text-ydoc'].yDocToMarkup(doc, 'content'))
const init = () => {
  const d = new Y.Doc()
  Y.applyUpdate(d, source)
  return d
}
const hub = init()
const original = ast(hub)
const clients = Array.from({ length: peers }, init)
const processHandle = spawn(process.argv[2], [], { stdio: ['pipe', 'pipe', 'inherit'] })
const finished = once(processHandle, 'exit')
const responses = createInterface({ input: processHandle.stdout })[Symbol.asyncIterator]()
let vector
async function exchange(edit, online, finish = false) {
  const message = { edit, finish }
  if (online) {
    message.incoming = Array.from(Y.encodeStateAsUpdate(hub, vector))
    message.vector = Array.from(Y.encodeStateVector(hub))
  }
  processHandle.stdin.write(JSON.stringify(message) + '\n')
  const line = await responses.next()
  assert(!line.done, 'native peer closed unexpectedly')
  const reply = JSON.parse(line.value)
  if (online) {
    vector = Uint8Array.from(reply.vector)
    Y.applyUpdate(hub, Uint8Array.from(reply.delta))
  } else {
    assert.equal(reply.delta, undefined)
  }
  return reply
}

const marker = (client, n) => '[' + client + '-' + n + ']'
let drops = 0, recoveries = 0, connected = true
try {
  await exchange(null, true)
  const start = performance.now()
  for (let n = 0; n < steps; n++) {
    await sleep(Math.max(0, start + n * period - performance.now()))
    const online = n % 20 < 6 || n % 20 >= 14
    if (connected && !online) drops++
    if (!connected && online) recoveries++
    connected = online
    // Every peer edits the same position before receiving any other peer's edits.
    const changes = await Promise.all(clients.map(async (doc, i) => {
      const field = doc.getXmlFragment('content').get(0).get(0)
      const before = Y.encodeStateVector(doc)
      field.insert(0, marker(i, n))
      return Y.encodeStateAsUpdate(doc, before)
    }))
    const packet = Y.mergeUpdates(changes.reverse())
    Y.applyUpdate(hub, packet)
    if (n % 3 === 0) Y.applyUpdate(hub, packet)
    await exchange(marker(peers, n), online)
    const diff = Y.encodeStateAsUpdate(hub, Y.encodeStateVector(clients[0]))
    // Each editor already holds its own operation, so transmit all concurrent changes.
    for (const peer of clients) {
      Y.applyUpdate(peer, packet)
      Y.applyUpdate(peer, diff)
    }
  }
  await sleep(Math.max(0, start + steps * period - performance.now()))
  const elapsed = Math.round(performance.now() - start)
  const final = await exchange(null, true, true)
  assert.equal(final.edits, steps)
  assert.equal(drops, 5)
  assert.equal(recoveries, 5)
  const expected = ast(hub)
  for (const editor of clients) assert.deepEqual(ast(editor), expected)
  assert.deepEqual(final.tree, expected)
  assert.deepEqual(expected.content.slice(1), original.content.slice(1))
  const text = expected.content[0].content.map(x => x.text).join('')
  const tokens = text.match(/\[\d+-\d+\]/g) ?? []
  assert.equal(tokens.length, (peers + 1) * steps)
  const unique = new Set(tokens)
  for (let i = 0; i <= peers; i++) {
    for (let n = 0; n < steps; n++) assert(unique.has(marker(i, n)))
  }
  processHandle.stdin.end()
  const [code] = await finished
  assert.equal(code, 0)
  console.log(JSON.stringify({ peers: peers + 1, cadenceMs: period, elapsedMs: elapsed,
    edits: unique.size, drops, recoveries, identicalTrees: peers + 1, untouchedSubtrees: expected.content.length - 1 }))
} finally {
  processHandle.stdin.end()
  if (processHandle.exitCode === null) processHandle.kill()
}
