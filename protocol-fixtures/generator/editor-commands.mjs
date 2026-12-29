// SPDX-License-Identifier: EPL-2.0
// Apply exactly one Rust operation to a real Yjs peer, including a concurrent
// insertion that did not exist when Android issued its command.
import { spawnSync } from 'node:child_process'
import { createRequire } from 'node:module'
import assert from 'node:assert/strict'
import { ref } from './reference.mjs'
const Y = createRequire(import.meta.url)('yjs')
const ast = d => JSON.parse(ref['text-ydoc'].yDocToMarkup(d, 'content'))
const cases = [
  [{ type: 'heading', level: 2 }, { type: 'heading', attrs: { level: 2 }, content: [] }],
  [{ type: 'image', 'file-id': 'blob-id', text: 'Diagram' },
    { type: 'image', attrs: { 'file-id': 'blob-id', alt: 'Diagram' } }],
  [{ type: 'reference', id: 'issue', objectclass: 'tracker:class:Issue', label: 'APP-17' },
    { type: 'reference', attrs: { id: 'issue', objectclass: 'tracker:class:Issue', label: 'APP-17' } }]
]
for (const [fields, expected] of cases) {
  const d = new Y.Doc()
  const p = new Y.XmlElement('paragraph')
  d.getXmlFragment('content').insert(0, [p])
  const text = new Y.XmlText()
  p.insert(0, [text])
  const consume = '/🎨'
  text.insert(0, consume)
  const command = { op: 'insert', index: 1, path: [0, 0], consume, ...fields }
  const input = JSON.stringify({ incoming: Array.from(Y.encodeStateAsUpdate(d)), command, finish: true }) + '\n'
  const peer = spawnSync(process.argv[2], [], { input, encoding: 'utf8' })
  assert.equal(peer.status, 0, peer.stderr)
  const output = JSON.parse(peer.stdout)
  const delta = Uint8Array.from(output.operation)
  const mirror = new Y.Doc()
  Y.applyUpdate(mirror, Y.encodeStateAsUpdate(d))
  Y.applyUpdate(mirror, delta)
  assert.deepEqual(ast(mirror), output.tree)
  text.insert(consume.length, 'keep')
  Y.applyUpdate(d, delta)
  Y.applyUpdate(d, delta)
  const blocks = ast(d).content
  assert.equal(blocks.length, 2)
  assert.equal(blocks[0].content[0].text, 'keep')
  assert.deepEqual(fields.type === 'heading' ? blocks[1] : blocks[1].content[0], expected)
}
console.log('Yjs accepted all three atomic editor commands and preserved the concurrent text')
