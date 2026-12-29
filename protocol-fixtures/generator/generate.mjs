// SPDX-License-Identifier: EPL-2.0
import assert from 'node:assert/strict'
import {join,dirname,resolve} from 'node:path'
import {readFileSync,writeFileSync,mkdirSync,readdirSync} from 'node:fs'
import {createHash} from 'node:crypto'
import {build} from 'esbuild'
import {createRequire} from 'node:module'
import {ref,root} from './reference.mjs'
import {contracts,domains} from './contracts.mjs'
import {documentQueries} from './document-queries.mjs'
import {requests} from './requests.mjs'
const require=createRequire(import.meta.url)
const Y=require('yjs'),aw=require('y-protocols/awareness')
const snappy=require('snappyjs')
const dir=join(root,'protocol-fixtures','golden')
const data={}
function emit(path,bytes){
 data[path]=Buffer.isBuffer(bytes)||bytes instanceof Uint8Array?Buffer.from(bytes):Buffer.from(JSON.stringify(bytes,null,2)+'\n')
}
const schema=contracts()
emit('contracts.json',schema)
emit('http.json',await requests())
const additional=await documentQueries()
emit('document-queries.json', additional)
const issue='tracker:class:Issue'
const docs=[],txs=[],cases=[]
const factory=new ref.core.TxFactory('account')
const txTime=1700000000000
const remember=tx=>{tx._id='tx'+txs.length;txs.push(tx);return tx}
const ranks=ref.rank.genRanks(200)
for(let i=0;i<200;i++){
 const tx=remember(factory.createTxCreateDoc(issue,'space',{title:'Task '+i,number:i,status:'s'+i%4,tags:['tag'+i%5],rank:ranks[i]},'issue'+i,txTime+i))
 docs.push(ref.core.TxProcessor.createDoc2Doc(tx))
}
for(let i=0;i<200;i++){
 const tx=remember(factory.createTxUpdateDoc(issue,'space','issue'+i,{$inc:{number:1},$push:{tags:'updated'},'details.owner':'u'+i%7},true,txTime+200+i))
 ref.core.TxProcessor.updateDoc2Doc(docs[i],tx)
}
for(let i=0;i<50;i++){
 const tx=remember(factory.createTxMixin('issue'+i,issue,'space','test:mixin:Audit',{verified:i%2===0},txTime+400+i))
 ref.core.TxProcessor.updateMixin4Doc(docs[i],tx)
}
for(let i=150;i<200;i++)remember(factory.createTxRemoveDoc(issue,'space','issue'+i,txTime+500+i))
docs.length=150
const hierarchy={getBaseClass:v=>v,isDerived:(a,b)=>a===b,findAttribute:()=>undefined}
for(let i=0;i<100;i++){
 const query=[{number:{$gte:i,$lt:i+25}},{status:{$in:['s'+i%4]}},{tags:'tag'+i%5},{'details.owner':'u'+i%7},{title:{$like:'%'+i+'%'}}][i%5]
 const ids=ref.core.matchQuery(docs,query,issue,hierarchy).map(d=>d._id)
 cases.push({query,ids})
}
assert(cases.some(t=>t.ids.length>1))
const conditions=Array.from({length:50},(_,i)=>{
 const id='issue'+i
 const tx=factory.createTxUpdateDoc(issue,'space',id,{approved:true},true,txTime+i)
 tx._id='inner'+i
 const outer=factory.createTxApplyIf('space','gate',[{_class:issue,query:{_id:id,number:i+(i%2)}}],[],[tx],undefined,true,[],txTime+i)
 outer._id='outer'+i
 return {tx:outer,expected:i%2===1}
})
const attachment=factory.createTxCollectionCUD(issue,'issue0','space','messages',
 factory.createTxCreateDoc('chunter:class:ChatMessage','space',{message:'Reply'},'message',txTime),txTime)
attachment._id='attachment'
emit('transactions.json',{txs,docs,cases,conditions,attachment,attached:ref.core.TxProcessor.createDoc2Doc(attachment)})
emit('ranks.json',{ranks,middle:ref.rank.makeRank(),between:ref.rank.makeRank(ranks[1],ranks[2])})
const rpc=new ref.rpc.RPCHandler()
const calls={loadModel:[0,null],getAccount:[],findAll:[issue,cases[0].query,{sort:{number:1},limit:30}],tx:[txs[0]],
 loadChunk:['tracker',1],getDomainHash:['tracker'],closeChunk:[1],loadDocs:['tracker',['issue0']],searchFulltext:['Task',{}]}
const frames=Object.entries(calls).map(([method,params],i)=>({method,params,meta:{},id:i+1,time:txTime+i}))
frames.push({id:2,result:{account:'account',text:'नमस्ते 🌿'}},{id:4,result:docs.slice(0,3)},{id:9,error:{code:'platform:status:BadRequest',params:{},severity:4}})
emit('hello.json',{method:'hello',params:[],id:-1,binary:true,compression:true})
emit('rpc.json',frames)
for(const [i,f] of frames.entries()){
 const body=rpc.serialize(f,true)
 const parsed=rpc.protoDeserialize(body,true)
 assert.deepEqual(JSON.parse(JSON.stringify(parsed)),JSON.parse(JSON.stringify(f)))
 emit('rpc/'+i+'.msgpack',body)
 emit('rpc/'+i+'.snappy',snappy.compress(body))
}
const rich={type:'doc',content:[
 {type:'heading',attrs:{level:2},content:[{type:'text',text:'Project'}]},
 {type:'paragraph',content:[{type:'text',text:'नमस्ते 👋',marks:[{type:'bold'}]},{type:'text',text:' world',marks:[{type:'italic'}]}]},
 {type:'taskList',content:[{type:'taskItem',attrs:{checked:false},content:[{type:'paragraph',content:[{type:'text',text:'Deploy'}]}]}]},
 {type:'table',content:[{type:'tableRow',content:[{type:'tableCell',content:[{type:'paragraph',content:[{type:'text',text:'A'}]}]}]}]},
 {type:'futureDiagram',attrs:{vendor:{version:2},raw:'{hidden}'},content:[{type:'text',text:'preserve'}]}]}
const y=ref['text-ydoc'],source=y.jsonToYDoc(rich,'content')
const doc=new Y.Doc()
doc.clientID=101
// Y.XmlElement.clone() omits non-string attributes in Yjs 13.6.27.
// Copy every element into a deterministic client without coercing typed attributes.
function copyXml(n){
 if(n instanceof Y.XmlText)return n.clone()
 const element=new Y.XmlElement(n.nodeName)
 for(const [key,value] of Object.entries(n.getAttributes()))element.setAttribute(key,value)
 element.insert(0,n.toArray().map(copyXml))
 return element
}
doc.getXmlFragment('content').push(source.getXmlFragment('content').toArray().map(copyXml))
const update=Y.encodeStateAsUpdate(doc)
const markup=d=>JSON.parse(y.yDocToMarkup(d,'content'))
assert.deepEqual(markup(doc),markup(source))
assert.equal(markup(doc).content[2].content[0].attrs.checked,false)
assert.equal(markup(doc).content.at(-1).attrs.vendor.version,2)
emit('crdt/tiptap_complex_doc.bin',update)
emit('crdt/tiptap_complex_doc.json',markup(doc))
const other=new Y.Doc();other.clientID=103;Y.applyUpdate(other,update)
const vector=Y.encodeStateVector(doc)
const peer=new Y.Doc();peer.clientID=102;Y.applyUpdate(peer,update)
for(const [d,text] of [[peer,'A'],[other,'B']])d.getXmlFragment('content').get(0).get(0).insert(2,text)
for(const [index,d] of [peer,other].entries())emit('crdt/peer'+index+'.bin',Y.encodeStateAsUpdate(d,vector))
Y.applyUpdate(peer,Y.encodeStateAsUpdate(other,vector))
emit('crdt/merged.json',markup(peer))
const types=['Authentication','SyncStepOne','SyncStepTwo','Update','Awareness']
const provider=await build({stdin:{contents:types.map(t=>'export { '+t+'Message } from "./node_modules/@hocuspocus/provider/src/OutgoingMessages/'+t+'Message.ts"').join('\n'),resolveDir:join(root,'protocol-fixtures/generator')},bundle:true,platform:'node',write:false,format:'cjs',packages:'external'})
const api={exports:{}}
Function('module','exports','require',provider.outputFiles[0].text)(api,api.exports,require)
const awareness=new aw.Awareness(doc)
awareness.setLocalState({user:{id:'account',name:'Editor',color:'#4F75FF'}})
const documentName=ref['collaborator-client'].encodeDocumentId('workspace',ref.core.makeCollabId('document:class:Document','doc','content'))
for(const name of types){
 const msg=new api.exports[name+'Message']()
 msg.get({token:'test-session',documentName,document:doc,update,awareness,clients:[101]})
 emit('crdt/'+name+'.bin',msg.toUint8Array())
}
awareness.destroy()
const sha=bytes=>createHash('sha256').update(bytes).digest('hex')
emit('manifest.json',Object.fromEntries(Object.entries(data).map(([k,v])=>[k,sha(v)])))
const write=process.argv.includes('--write')
for(const [file,bytes] of Object.entries(data)){
 const target=join(dir,file)
 if(write){mkdirSync(dirname(target),{recursive:true});writeFileSync(target,bytes)}
 assert(bytes.equals(readFileSync(target)),'Reference drift in '+file)
}
const paths=readdirSync(dir,{recursive:true,withFileTypes:true}).filter(e=>e.isFile())
assert.equal(paths.length,Object.keys(data).length)
const matrix=readFileSync(join(root,'PROTOCOL_PARITY_MATRIX.md'),'utf8')
for(const domain of domains)assert(matrix.includes('| '+domain+' |'),'Matrix missing '+domain)
console.log(JSON.stringify({goldens:paths.length,domains:domains.length,classes:schema.model.flatMap(v=>v.classes).length,
 accountMethods:schema.accounts.length,transactorMethods:schema.transport.length,referenceSources:Object.keys(schema.sources).length,
 transactions:txs.length,queries:cases.length,memdb:additional.cases.length,projections:additional.projection.cases.length,conditional:conditions.length,frames:frames.length,http:21}))
