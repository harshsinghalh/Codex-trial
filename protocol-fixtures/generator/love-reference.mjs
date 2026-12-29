// SPDX-License-Identifier: EPL-2.0
// Extract Love's client requests, role checks and room constants without a network or a workspace.
import assert from 'node:assert/strict'
import { randomUUID } from 'node:crypto'
import { readFileSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { runInNewContext } from 'node:vm'
import { transformSync } from 'esbuild'

const source = name => readFileSync(join(process.argv[2], name), 'utf8')
const plugin = file => source('plugins/love-resources/src/' + file + '.ts')
const match = (text, pattern) => {
  const part = text.match(pattern)?.[0]
  assert.ok(part, String(pattern))
  return part
}
const execute = (typescript, bindings = {}) => {
  const module = { exports: {} }
  const { code } = transformSync(typescript, { loader: 'ts', format: 'cjs' })
  runInNewContext(code, { module, ...bindings }, { timeout: 1000 })
  return module.exports
}

const types = source('plugins/love/src/types.ts')
const { RoomType, RoomAccess } = execute(match(types, /export enum RoomAccess [\s\S]*?\n}/) + '\n' +
  match(types, /export enum RoomType [\s\S]*?\n}/))
const rooms = Object.keys(RoomType).filter(name => typeof RoomType[name] === 'number')
const access = Object.keys(RoomAccess).filter(name => typeof RoomAccess[name] === 'number')
assert.deepEqual(rooms, ['Video', 'Audio', 'Reception'])
assert.deepEqual(access, ['Open', 'Knock', 'DND'])

const participants = [
  { _id: 'attendee-1', person: 'member', room: 'blue', modifiedOn: 10 },
  { _id: 'attendee-2', person: 'assistant', room: 'blue', modifiedOn: 20 },
  { _id: 'attendee-3', person: 'assistant', room: 'yellow', modifiedOn: 30 },
  { _id: 'attendee-4', person: 'member', room: 'yellow', modifiedOn: 40 }
]
const { filterParticipantInfo } = execute('export ' + match(plugin('stores'),
  /async function filterParticipantInfo [\s\S]*?\n}/), {
  aiBotSocialIdentityStore: {}, get: () => ({ _id: 'identity' }), getPersonRefByPersonId: async () => 'assistant'
})
const visible = Array.from(await filterParticipantInfo(participants), item => item._id)
assert.deepEqual(visible, ['attendee-4', 'attendee-2', 'attendee-3'])

const workspace = '00000000-0000-4000-8000-000000000001'
const room = { _id: 'room-7', name: 'Design_शोध' }
const person = { _id: 'member', name: 'Lovelace,Ada' }
const endpoint = 'https://tenant.invalid/prefix/love/'
const sentinel = randomUUID()
let request
const { LoveClient } = execute(
  match(source('foundations/core/packages/core/src/utils.ts'), /export function concatLink [\s\S]*?\n}/) +
  '\n' + match(plugin('loveClient'), /export class LoveClient [\s\S]*?\n}/), {
    love: { metadata: { ServiceEnpdoint: 'service' } },
    presentation: { metadata: { WorkspaceUuid: 'workspace' } },
    getMetadata: key => ({ workspace, service: endpoint })[key],
    getCurrentEmployee: () => person._id,
    getPersonByPersonRef: async id => id === person._id ? person : undefined,
    getPlatformToken: () => sentinel,
    fetch: async (url, init) => {
      assert.equal(init.headers.Authorization, 'Bearer ' + sentinel)
      request = { url, method: init.method, contentType: init.headers['Content-Type'], body: JSON.parse(init.body) }
      return { text: async () => 'plain-response' }
    }
  })
assert.equal(await new LoveClient().getRoomToken(room), 'plain-response')
assert.equal(request.url, endpoint + 'getToken')
assert.equal(request.method, 'POST')
assert.equal(request.contentType, 'application/json')
assert.deepEqual(request.body, {
  roomName: [workspace, room.name, room._id].join('_'), _id: person._id, participantName: person.name
})

const server = source('services/love/src/main.ts')
assert.ok(server.includes("app.post('/getToken'"))
const { hasWorkspaceAccess } = execute('export ' + match(server, /function hasWorkspaceAccess [\s\S]*?\n}/),
  { extractToken: headers => headers.claims, decodeToken: claims => claims })
const cases = [
  ['workspace member', { workspace }, true],
  ['no identity', undefined, false],
  ['different workspace', { workspace: 'another' }, false],
  ['guest', { workspace, extra: { guest: 'true' } }, false],
  ['read only', { workspace, extra: { readonly: 'true' } }, false]
]
const decisions = cases.map(([name, claims, expected]) => {
  const allowed = hasWorkspaceAccess(request.body.roomName, { headers: { claims } })
  assert.equal(allowed, expected, name)
  return { name, allowed }
})
// Exercise both sides of the web client against a recording Pulse transport.
async function capture(file, run) {
  let actor = person._id
  const messages = []
  const client = {
    put: async (key, data, ttl) => messages.push({ key, data, ttl }),
    delete: async key => messages.push({ delete: key })
  }
  const { record } = execute(plugin(file).replace(/^import .+$/gm, '') +
    '\nexport async function record (room, other) {\n' +
    'const req = { from: getCurrentEmployee(), meetingId: room };\n' +
    'activeRequestsMap = new Map([["key", req]]); activeRequestKey = "key";\n' +
    run + '\n}', {
    presentation: { metadata: { WorkspaceUuid: 'workspace' } },
    getMetadata: () => workspace, getCurrentEmployee: () => actor,
    getCurrentAccount: () => ({ role: 'USER' }), AccountRole: { ReadOnlyGuest: 'GUEST' },
    createPulseClient: async () => client, switchActor: id => { actor = id },
    joinOrCreateMeetingByInvite: async id => assert.equal(id, room._id)
  })
  await record(room._id, 'other')
  assert.deepEqual(messages.map(m => m.ttl), [5, 2, undefined])
  assert.equal(messages[2].delete, messages[0].key)
  return messages
}
const knock = await capture('joinRequests', `
  requestMeetingId = room
  await updateJoinRequest()
  switchActor(other)
  await responseToJoinRequest(req, true)
  switchActor(req.from)
  await cancelJoinRequest()
`)
const invitation = await capture('invites', `
  requestPersons = [other]
  await updateInvites(requestPersons, room)
  switchActor(other)
  await responseToInviteRequest(false)
  switchActor(req.from)
  await cancelInvites(room)
`)
const fixture = {
  rooms: rooms.map(name => ({ name, id: RoomType[name] })),
  access: access.map(name => ({ name, id: RoomAccess[name] })),
  participants, visible, request, decisions, knock, invitation
}
const output = JSON.stringify(fixture, null, 2)
assert.ok(!output.includes(sentinel))
writeFileSync(process.argv[3], output + '\n')
console.log('Love reference verified room types, access states, participant selection, token request, five claim cases and both Pulse exchanges')
