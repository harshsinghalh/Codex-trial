// SPDX-License-Identifier: EPL-2.0
// Feed the tagged Huly Hierarchy and MemDb directly, including joins before filtering.
import assert from 'node:assert/strict'
import ts from 'typescript'
import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { createHash } from 'node:crypto'
import { ref, platform } from './reference.mjs'

function projectData () {
  const path = 'foundations/server/packages/postgres/src/utils.ts'
  const source = readFileSync(join(platform, path), 'utf8')
  const tree = ts.createSourceFile(path, source, ts.ScriptTarget.Latest, true)
  const method = tree.statements.find(n => ts.isFunctionDeclaration(n) && n.name?.text === 'filterProjection')
  assert(method)
  const code = ts.transpileModule(method.getText(tree), {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 }
  }).outputText
  const api = {}
  Function('exports', code)(api)
  const row = { title: 'offline', details: { color: 'red', meta: { count: 3, star: true } }, done: false }
  const cases = [
    { title: 1 }, { done: 0 }, { 'details.meta.count': 1 }, { 'details.meta.star': 0 },
    { title: 1, 'details.color': 1, done: 0 }, { 'details.color': 0 }, { details: 1 }, { unknown: 1 }
  ].map(projection => ({ projection, data: api.filterProjection(structuredClone(row), projection) }))
  return { path, sha256: createHash('sha256').update(source).digest('hex'), row, cases }
}

// Execute the tagged middleware's findAll and cleanQuery methods. The incoming
// page comes from the same upstream MemDb as the uncompressed reference rows.
async function compactPage (model, issue, lookup) {
  const path = 'foundations/server/packages/middleware/src/lookup.ts'
  const source = readFileSync(join(platform, path), 'utf8')
  const tree = ts.createSourceFile(path, source, ts.ScriptTarget.Latest, true)
  const type = tree.statements.find(n => ts.isClassDeclaration(n) && n.name?.text === 'LookupMiddleware')
  const methods = type.members.filter(n => ts.isMethodDeclaration(n) && ['findAll', 'cleanQuery'].includes(n.name.getText(tree)))
  assert.equal(methods.length, 2)
  const body = methods.map(m => m.getText(tree)).join('\n')
  const code = ts.transpileModule('export class Page { ' + body + ' }', {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 }
  }).outputText
  const api = {}
  Function('exports', 'clone', 'toFindResult', code)(api, ref.core.clone, ref.core.toFindResult)
  const middleware = new api.Page()
  middleware.provideFindAll = (_, kind, q, options) => model.findAll(kind, q, options)
  const filter = { space: 'sample', modifiedOn: 1 }
  const options = { lookup, sort: { _id: 1 }, limit: 4 }
  const full = await model.findAll(issue, filter, options)
  const result = await middleware.findAll({}, issue, filter, options)
  assert(result.lookupMap && result[0].$lookup.owner === result[2].$lookup.owner)
  assert(result[0].space === undefined && result[0].modifiedOn === undefined)
  return { path, sha256: createHash('sha256').update(source).digest('hex'),
    request: [issue, filter, options], full: Array.from(full),
    response: { dataType: 'TotalArray', total: result.total, value: Array.from(result), lookupMap: result.lookupMap } }
}

export async function documentQueries () {
  const issue = 'tracker:class:Issue'
  const person = 'contact:class:Person'
  const project = 'tracker:class:Project'
  const message = 'chunter:class:ChatMessage'
  const sub = 'example:class:Escalation'
  const hierarchy = new ref.core.Hierarchy()
  const factory = new ref.core.TxFactory('test-account')
  const classes = [[issue], [sub, issue], [person], [project], [message]]
  for (const [name, parent] of classes) {
    const attributes = { kind: ref.core.ClassifierKind.CLASS, ...(parent && { extends: parent }) }
    hierarchy.tx(factory.createTxCreateDoc('core:class:Class', 'model', attributes, name, 1700000000000))
  }
  assert(hierarchy.isDerived(sub, issue))
  const model = new ref.core.MemDb(hierarchy)
  const documents = []
  function add (_class, _id, attributes) {
    const doc = { _class, _id, space: 'sample', modifiedOn: 1, ...attributes }
    documents.push(doc)
    model.addDoc(structuredClone(doc))
  }
  add(issue, 'a', {
    title: 'Build Login', owner: 'u1', points: 0, tags: ['mobile', 'priority'], note: null,
    parts: [{ name: 'draft', labels: ['new'] }, { name: 'review', labels: ['open', 'new'] }]
  })
  add(sub, 'b', {
    title: 'BUILD audit', owner: 'u2', points: 4, tags: ['mobile'], note: '', parts: []
  })
  add(issue, 'c', { title: 'Release', owner: 'u1', tags: [], parts: [{ name: 'ship', labels: [] }] })
  add(issue, 'd', { title: 'Build audit', owner: 'u2', points: null, tags: ['ops'], parts: [] })
  add(person, 'u1', { name: 'Sana', team: 'p1' })
  add(person, 'u2', { name: 'Ravi', team: 'p2' })
  add(project, 'p1', { title: 'Docs' })
  add(project, 'p2', { title: 'Mobile' })
  add(message, 'm1', { attachedTo: 'a', author: 'u2', links: ['a', 'c'], body: 'opened' })
  add(message, 'm2', { attachedTo: 'a', author: 'u1', links: ['c'], body: 'reviewed' })
  add(message, 'm3', { attachedTo: 'b', author: 'u1', links: ['d'], body: 'shipped' })

  const cases = []
  async function capture (filter, options = {}) {
    const docs = await model.findAll(issue, filter, options)
    cases.push({ filter, options, ids: docs.map(x => x._id),
      ...(options.lookup && { resolved: docs.map(x => x.$lookup) }) })
  }
  for (const key of ['note', 'points', 'parts.name', 'parts.0.name']) {
    for (const comparison of [null, { $ne: null }, { $exists: true }, { $exists: false }]) {
      await capture({ [key]: comparison })
    }
  }
  for (const condition of [0, 1, 2, { $gt: 0 }, { $gte: 2 }, { $lt: 2 }, { $lte: 1 }]) {
    await capture({ tags: { $size: condition } })
  }
  for (const filter of [
    { tags: { $ne: 'mobile' } }, { tags: { $ne: ['mobile'] } }, { tags: { $all: ['mobile', 'priority'] } },
    { 'parts.name': 'review' }, { 'parts.0.name': 'draft' }, { 'parts.labels': { $in: ['open'] } },
    { 'parts.labels': { $size: 3 } }, { 'parts.name': { $nin: ['ship', 'review'] } },
    { title: { $regex: { $regex: '^build ', $options: 'i' } } },
    { title: { $regex: { $regex: '^Build', $options: '' } } }, { title: { $like: '%AUDIT' } },
    { points: { $lt: 2 } }, { points: { $gte: 0 } }, { points: { $lte: 0 } },
    { points: { $in: ['4'] } }, { points: { $nin: [null, '0'] } }
  ]) await capture(filter)
  const owner = { owner: [person, { team: project }] }
  const replies = { _id: { replies: message, linked: [message, 'links'] } }
  await capture({ '$lookup.owner.name': 'Ravi' }, { lookup: { owner: person } })
  await capture({ '$lookup.owner.$lookup.team.title': 'Docs' }, { lookup: owner })
  await capture({ '$lookup.replies.body': 'reviewed' }, { lookup: replies })
  await capture({ '$lookup.linked': { $size: 0 } }, { lookup: replies })
  await capture({}, { lookup: { ...owner, ...replies }, sort: { '$lookup.owner.name': 1, _id: -1 }, limit: 3 })
  assert(cases.some(c => c.resolved?.some(r => r.linked?.length > 0)))
  const compact = await compactPage(model, issue, { ...owner, ...replies })
  return { classes, issue, documents, cases, projection: projectData(), compact }
}
