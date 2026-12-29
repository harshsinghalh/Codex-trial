// Run on Node 24 against an unpacked hcengineering/platform v0.7.426 tree.
// Isolate the pure recurrence functions, then capture inputs and exact expected timestamps.
import {readFileSync, writeFileSync} from 'node:fs'
import {createHash} from 'node:crypto'
import {stripTypeScriptTypes} from 'node:module'
import assert from 'node:assert/strict'
import {join} from 'node:path'
process.env.TZ = 'UTC'
const at = process.argv[2]
const read = name => readFileSync(join(at,'plugins/calendar/src',name),'utf8')
const src = read('utils.ts')
const tests = read('__tests__/utils.test.ts')
const body = src.slice(src.indexOf('export function generateRecurringValues'),src.indexOf('function getReccuringEventInstances'))
const encoding = src.slice(src.indexOf('function encodeToBase32Hex'),src.indexOf('export function getPrimaryCalendar'))
const compile = s => stripTypeScriptTypes(s.replaceAll('export function','function '))
const {expand,encode} = Function(compile(body+encoding)+'\nreturn {expand:generateRecurringValues,encode:encodeToBase32Hex}')()
const fixtures = []
let title
const it = (name,run) => { title = name; run() }
function generateRecurringValues(rule,start,from,to) {
    const row = {title,rule,start,from,to}
    fixtures.push(row)
    try {
        row.expected = expand(rule,start,from,to)
        return row.expected
    } catch (e) {
        row.error = e.message
        throw e
    }
}
const expect = x => ({
    toBe: value => assert.equal(x,value),
    toThrow: msg => assert.throws(x,e=>e.message===msg)
})
Function('describe','it','expect','generateRecurringValues',compile(tests.slice(tests.indexOf('describe('))))(
    (_,f)=>f(),it,expect,generateRecurringValues)
assert.equal(fixtures.length,13)
const hash = s => createHash('sha256').update(s).digest('hex')
const example = '67748580abcde01234ffffff'
const reference = {version:'v0.7.426',source:hash(src),tests:hash(tests),example,encoded:encode(example),fixtures}
writeFileSync(process.argv[3], JSON.stringify(reference,null,2)+'\n')
console.log('Upstream assertions passed for',fixtures.length,'cases')
