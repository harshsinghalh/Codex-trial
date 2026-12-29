// SPDX-License-Identifier: EPL-2.0
import assert from 'node:assert/strict'
import { readFileSync, writeFileSync } from 'node:fs'
import { stripTypeScriptTypes } from 'node:module'
import { join } from 'node:path'

const plugins = join(process.argv[2], 'plugins')
const tracker = readFileSync(join(plugins, 'tracker/src/index.ts'), 'utf8')

function entries (name) {
  const body = tracker.split('export enum ' + name + ' {')[1].split('}')[0]
  return body.trim().split(',').map(line => line.trim().split(' = ')[0])
}

const cases = []
for (const name of ['Component', 'Milestone']) {
  const field = name.toLowerCase()
  const editor = readFileSync(join(plugins, 'tracker-resources/src/components', field + 's', name + 'Editor.svelte'), 'utf8')
  const handler = 'handle' + name + 'IdChanged'
  const start = editor.indexOf('const ' + handler)
  const end = editor.indexOf('\n  }\n', start)
  assert.ok(start > 0 && end > start)
  const body = stripTypeScriptTypes(editor.slice(start, end + 4))
  // Run the pinned web handler with a recording update client, without importing the Svelte UI.
  const bind = Function('value', 'client', 'isEditable', 'isAction', 'Analytics', 'TrackerEvents', 'dispatch', body + '\nreturn ' + handler)
  for (const [count, target] of [[1, 'target'], [2, 'target'], [2, null], [1, 'old']]) {
    const issues = Array.from({ length: count }, (_, i) => ({
      _id: 'i' + i, _class: 'tracker:class:Issue', space: 'p', [field]: 'old'
    }))
    const changes = []
    const client = { async update (item, patch) { changes.push({ id: item._id, patch }) } }
    const change = bind(count === 1 ? issues[0] : issues, client, true, false, { handleEvent () {} }, {}, () => {})
    await change(target)
    assert.deepEqual(changes, target === 'old' ? [] : issues.map(item => ({ id: item._id, patch: { [field]: target } })))
    cases.push({ name, issues, target, changes })
  }
}
const result = {
  priorities: entries('IssuePriority'),
  milestones: entries('MilestoneStatus'),
  grouping: entries('IssuesGrouping'),
  ordering: entries('IssuesOrdering'),
  cases
}
writeFileSync(process.argv[3], JSON.stringify(result, null, 2) + '\n')
