// SPDX-License-Identifier: EPL-2.0
// Evaluate the pinned conversion at local midnight in each time zone.
import {readFileSync, writeFileSync} from 'node:fs'
import {join} from 'node:path'
import {stripTypeScriptTypes} from 'node:module'
import assert from 'node:assert/strict'
const file = readFileSync(join(process.argv[2], 'plugins/hr/src/utils.ts'), 'utf8')
const fn = file.match(/export function timeToTzDate\s*\([\s\S]*?\n\}/)?.[0]
assert.ok(fn)
const convert = Function(stripTypeScriptTypes(fn.replace('export ', '')) + '\nreturn timeToTzDate')()
const samples = []
for (const [zone, dates] of [
    ['Asia/Kolkata', ['2024-02-29','2027-01-01']],
    ['Asia/Kathmandu', ['2025-05-02']],
    ['America/New_York', ['2026-03-08','2026-03-09','2026-11-01','2026-11-02']],
    ['Australia/Lord_Howe', ['2026-04-05','2026-04-06']],
    ['UTC', ['2026-12-31']]
]) {
    process.env.TZ = zone
    for (const date of dates) {
        const at = new Date(date + 'T00:00:00').getTime()
        samples.push({zone, date, expected:convert(at)})
    }
}
assert.equal(samples[0].expected.offset,-330)
assert.equal(samples[3].expected.offset-samples[4].expected.offset,60)
writeFileSync(process.argv[3], JSON.stringify(samples, null, 2)+'\n')
console.log('Upstream HR timeToTzDate produced', samples.length, 'local date examples')
