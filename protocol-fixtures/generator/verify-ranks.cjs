// Usage: NODE_PATH=/path/to/node_modules node tools/ranks.cjs > /tmp/ranks.tsv
const { LexoRank } = require('lexorank')
const rows=[]
let seed=101
for (let n=0;n<10000;n++) {
  seed=(Math.imul(seed,1664525)+1013904223)>>>0
  const i=seed%(rows.length+1)
  const left=rows[i-1],right=rows[i]
  const key=left?(right?left.between(right):left.genNext()):(right?right.genPrev():LexoRank.middle())
  process.stdout.write([left?.toString(),right?.toString(),key.toString()].join('\t')+'\n')
  rows.splice(i,0,key)
}
