// SPDX-License-Identifier: EPL-2.0
import {build} from 'esbuild'
import {readFileSync, readdirSync, existsSync} from 'node:fs'
import {join,dirname,resolve} from 'node:path'
import {createRequire} from 'node:module'
import {fileURLToPath} from 'node:url'
const cwd=dirname(fileURLToPath(import.meta.url))
export const root=resolve(cwd,'../..')
export const platform=join(root,'ref/platform')
const aliases={}
for(const prefix of ['foundations/core/packages','foundations/communication/packages']){
  for(const folder of readdirSync(join(platform,prefix))){
    const p=join(platform,prefix,folder)
    if(existsSync(join(p,'package.json')))aliases[JSON.parse(readFileSync(join(p,'package.json'))).name]=join(p,'src')
  }
}
const modules=['rpc','core','rank','account-client','collaborator-client','text-ydoc','communication-rest-client']
const result=await build({
  absWorkingDir:cwd,platform:'node',target:'node22',bundle:true,format:'cjs',write:false,
  stdin:{contents:modules.map((key,i)=>'import * as p'+i+' from "@hcengineering/'+key+'";exports["'+key+'"]=p'+i+';').join('\n'),resolveDir:cwd},
  tsconfigRaw:{compilerOptions:{experimentalDecorators:true,useDefineForClassFields:false}},
  alias:aliases,external:['yjs','y-protocols','msgpackr','snappyjs'],nodePaths:[join(cwd,'node_modules')]
})
export const ref={}
Function('exports','require','__dirname',result.outputFiles[0].text)(ref,createRequire(import.meta.url),cwd)
