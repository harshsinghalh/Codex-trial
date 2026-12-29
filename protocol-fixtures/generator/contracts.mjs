// SPDX-License-Identifier: EPL-2.0
import {readFileSync, readdirSync, existsSync} from 'node:fs'
import {join} from 'node:path'
import {createHash} from 'node:crypto'
import assert from 'node:assert/strict'
import ts from 'typescript'
import {platform} from './reference.mjs'
const core='foundations/core/packages'
const read=p=>readFileSync(join(platform,p),'utf8')
const files=dir=>readdirSync(join(platform,dir),{recursive:true}).sort().filter(f=>f.endsWith('.ts')&&!f.includes('__tests__')).map(f=>join(dir,f))
const sha=s=> createHash('sha256').update(s).digest('hex')
const parse=path=>ts.createSourceFile(path,read(path),ts.ScriptTarget.Latest,true)
export const domains='tracker chunter document drive calendar time contact recruit hr love notification inbox card view'.split(' ')
const modelId=s=>s.replace(/^([\w]+)\.(class|mixin)\.(\w+)$/,'$1:$2:$3')
function schema(name){
 const sources=files(name==='core'?core+'/core/src':'plugins/'+name+'/src')
 const plugin=sources.map(read).join('\n')
 if(name!=='core')assert(plugin.includes("= '"+name+"' as Plugin"),name)
 const classes=[], ids=new Set()
 for(const path of [...sources,...files('models/'+name+'/src')]){
  const unit=parse(path)
  function visit(node){
   if(ts.isPropertyAssignment(node)&&['class','mixin'].includes(node.name.getText())&&ts.isObjectLiteralExpression(node.initializer)){
    for(const item of node.initializer.properties)if(item.name&&ts.isIdentifier(item.name)&&item.initializer?.getText().startsWith("'' as Ref<"))ids.add([name,node.name.getText(),item.name.getText()].join(':'))
   }
   if(ts.isClassDeclaration(node)){
    const model=ts.getDecorators(node)?.find(d=>d.expression.expression?.getText()==='Model')
    if(model){
     const [id,base,domain]=model.expression.arguments.map(x=>modelId(x.getText()))
     classes.push({id,base,domain,path,line:unit.getLineAndCharacterOfPosition(node.getStart()).line+1,
      fields:node.members.filter(ts.isPropertyDeclaration).map(f=>({key:f.name.getText(),type:f.type?.getText(),optional:!!f.questionToken}))})
    }
   }
   ts.forEachChild(node,visit)
  }
  visit(unit)
 }
 assert(classes.length||name==='inbox',name)
 return {plugin:name,ids:[...ids].sort(),classes,sourceDigest:sha(plugin)}
}
export function contracts(){
 const model=[...domains,'core','activity','task'].map(schema)
 const account=read(core+'/account-client/src/client.ts')
 const socket=read(core+'/client-resources/src/connection.ts')
 const services=read('dev/docker-compose.yaml')
 const selfhost=read('../huly-selfhost/compose.yml')
 const front=read('server/front/src/index.ts').split("app.get('/config.json'")[1].split('res.status')[0]
 const methods=s=>[...new Set([...s.matchAll(/method:\s*'([^']+)'/g)].map(m=>m[1]))].sort()
 const accounts=methods(account).filter(v=>!['POST','PUT','DELETE'].includes(v))
 const transport=methods(socket)
 const sorted=s=>[...s.matchAll(/^  ([a-zA-Z0-9_-]+):\s*$/gm)].map(x=>x[1])
 const sources=['ARCHITECTURE_OVERVIEW.md','dev/docker-compose.yaml','../huly-selfhost/compose.yml',
 'server/server-pipeline/src/pipeline.ts','packages/presentation/src/pipeline.ts','server/collaborator/src/server.ts',
 'plugins/text-editor-resources/src/provider/hocuspocus.ts','foundations/hulylake/server/src/main.rs',
 'foundations/communication/packages/rest-client/src/rest.ts','server/front/src/index.ts',
 ...['platform','core','client','client-resources','api-client','rpc','account-client','collaborator-client','text-ydoc','rank','query'].flatMap(k=>files(core+'/'+k+'/src'))]
 const colors=['_colors.scss','_lumia-colors.scss','_vars.scss'].map(f=>read('packages/theme/styles/'+f)).join('\n')
 const theme=[...colors.matchAll(/(--[\w-]+)\s*:\s*([^;\n]+);/g)].map(m=>[m[1],m[2]])
 assert(accounts.includes('login')&&accounts.includes('selectWorkspace')&&transport.includes('findAll'))
 return {model,accounts,transport,theme,front:[...front.matchAll(/([A-Z_]+): config\./g)].map(x=>x[1]),
  development:sorted(services.split('\nvolumes:')[0]),selfHost:sorted(selfhost.split('\nvolumes:')[0]),
  sources:Object.fromEntries(sources.map(f=>[f,sha(read(f))]))}
}
