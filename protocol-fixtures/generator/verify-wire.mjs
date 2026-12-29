// SPDX-License-Identifier: EPL-2.0
import {readFileSync} from 'node:fs'
import assert from 'node:assert/strict'
import {join} from 'node:path'
import {root,ref} from './reference.mjs'
const frames=JSON.parse(readFileSync(join(root,'protocol-fixtures/golden/rpc.json')))
const bytes=readFileSync(0)
const handler=new ref.rpc.RPCHandler()
let pos=0
for(const expected of frames){
 const n=bytes.readUInt32BE(pos)
 pos+=4
 assert.deepEqual(handler.protoDeserialize(bytes.subarray(pos,pos+n),true),expected)
 pos+=n
}
assert.equal(pos,bytes.length)
console.log('Node decoded',frames.length,'Rust requests and responses')
