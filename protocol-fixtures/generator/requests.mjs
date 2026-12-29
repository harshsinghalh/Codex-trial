// SPDX-License-Identifier: EPL-2.0
import {createServer} from 'node:http'
import {once} from 'node:events'
import assert from 'node:assert/strict'
import {ref} from './reference.mjs'
export async function requests(){
 const messages=[]
 const server=createServer(async(req,res)=>{
  const chunks=[]
  for await(const chunk of req)chunks.push(chunk)
  const data=chunks.length?JSON.parse(Buffer.concat(chunks).toString()):undefined
  messages.push({path:req.url,http:req.method,authenticated:req.headers.authorization==='Bearer test-session',data})
  const result=req.url.startsWith('/rpc/')?{content:{content:'value'}}:req.url.startsWith('/api/')?[]:{result:[]}
  res.writeHead(200,{'Content-Type':'application/json'})
  res.end(JSON.stringify(result))
 })
 server.listen(0,'127.0.0.1')
 await once(server,'listening')
 try{
  const host='http://127.0.0.1:'+server.address().port
  const address='test@example.invalid', token='test-session'
  const auth=ref['account-client'].getClient(host+'/account',undefined,1)
  await auth.login(address,'test-password')
  await auth.signUp(address,'test-password','First','Last')
  await auth.loginOtp(address)
  await auth.validateOtp(address,'123456')
  await auth.requestPasswordReset(address)
  const user=ref['account-client'].getClient(host+'/account',token,1)
  await user.getUserWorkspaces()
  await user.selectWorkspace('engineering')
  await user.createWorkspace('engineering','region')
  await user.getLoginInfoByToken()
  await user.changePassword('old','new')
  await user.requestPasswordSetup()
  await user.sendInvite(address,'USER')
  await user.getLoginWithWorkspaceInfo()
  const collab=ref['collaborator-client'].getClient('workspace',token,host)
  const target=ref.core.makeCollabId('document:class:Document','doc','content')
  await collab.getMarkup(target,'source')
  await collab.createMarkup(target,'value')
  await collab.updateMarkup(target,'value')
  const communication=ref['communication-rest-client'].createRestClient(host,'workspace',token)
  for(const f of ['findMessagesMeta','findMessagesGroups','findNotificationContexts','findNotifications'])await communication[f]({limit:10})
  const now=Date.now
  try{
   Date.now=()=>1700000000000
   await communication.removeMessage('channel','message','sender')
  } finally { Date.now=now }
  assert.equal(messages.length,21)
  messages.at(-1).data._id="domain-tx"
  return messages
 }finally{ server.closeAllConnections();server.close() }
}
