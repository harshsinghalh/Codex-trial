// Disposable, synthetic users only. Run from a new temporary directory.
import {resolve} from 'node:path'
import {pathToFileURL} from 'node:url'
import {existsSync,readFileSync,writeFileSync,unlinkSync,renameSync} from 'node:fs'
const {accountsServer}=await import(pathToFileURL(resolve(process.argv[2],'apps/api/src/testing.ts')))
const close=[]
const {server,person,app,call,capability,approval}=await accountsServer({after(fn){close.push(fn)}},{WORKSPACE_WORKER:'embedded'})
const owner=await person('Taylor','owner','default',7200000)
const reader=await person('Robin','member','default',7200000)
async function seed(id,input,h=owner){
 const r=await capability(id,input,h)
 if(r.status!==200) throw Error(id+' returned '+r.status)
 return r.body
}
const folder=await seed('drive.folder.create',{name:'Design reviews'})
const doc=await seed('office.document.create',{kind:'doc',name:'Launch notes',text:'Draft for the mobile team.'})
await seed('office.document.create',{kind:'sheet',name:'Field report',rows:[['Week','Visits'],['Week 1',19]],folder:folder.id})
const view=await seed('office.document.create',{kind:'doc',name:'Reading list',text:'Documents shared with the team.'},reader)
await seed('drive.access.grant',{id:view.id,subject:{kind:'user',id:'Taylor'},role:'viewer'},reader)
for(const title of ['Review launch notes','Schedule a design review']) await seed('todos.item.create',{title})
const room=await seed('chat.conversation.create',{kind:'space',people:['Robin'],name:'Design studio'})
await seed('chat.message.send',{conversation:room.id,text:'The field report is ready for review.'},reader)
await seed('chat.message.send',{conversation:room.id,text:'I added the launch notes to Drive.'})
await seed('chat.message.send',{conversation:room.id,text:'Should we review both tomorrow?'},reader)
const later=h=>new Date(Date.now()+h*3600000).toISOString()
for(const [id,body] of [
 ['calendar.event.create',{title:'Product review',time:{kind:'instant',start:later(23),end:later(24)}}],
 ['contacts.contact.create',{contact:{name:{full:'Robin Martin'},emails:['robin@example.invalid'],company:'Design studio'}}],
 ['projects.project.create',{title:'Mobile launch',summary:'Collect feedback and check the field report.'}],
 ['forms.form.create',{title:'Team feedback'}],
 ['sites.project.create',{name:'Project handbook'}],
 ['automation.flow.create',{name:'Report notes',starter:{event:'files.file.created',where:{kind:'sheet'}},step:{capability:'office.document.create',input:{kind:'doc',name:'Report notes'}}}],
 ['meet.meeting.create',{title:'Design review'}]
]){await seed(id,body);console.log(id,200)}
const probe=await app('Catalog check',owner)
const entries=await call('GET','/workspace-api/capabilities',undefined,probe.headers)
if(entries.status!==200)throw Error('Catalog response')
writeFileSync('caller.json',JSON.stringify(entries.body.map(({id,version,module,kind,channels,availability})=>({id,version,module,kind,channels,state:availability?.state}))))
console.log('Catalog',entries.body.length)
const denied=await capability('identity.embed.session.create',{fileId:doc.id},(await app('Reader test',reader)).headers)
if(denied.status===200)throw Error('Non-member opened a private file')
console.log('Unauthorized file denied',denied.status)
function record(file,data){writeFileSync(file+'.new',data,{mode:0o600});renameSync(file+'.new',file)}
server.app.server.prependListener('request',req=>{
 if(req.url.startsWith('/workspace-api/oauth/authorize?')&&req.headers.host==='127.0.0.1:4999')
  record('request.tmp','http://127.0.0.1:4999'+req.url)
})
await server.app.listen({host:'127.0.0.1',port:4999})
console.log('Disposable server ready')
let active=false
const timer=setInterval(async()=>{
 if(active||!existsSync('fixture.in'))return
 active=true
 try{
 const command=readFileSync('fixture.in','utf8').trim()
 unlinkSync('fixture.in')
 if(command==='stop'){clearInterval(timer);for(const fn of close)await fn();console.log('Clean shutdown');return}
 if(command==='update'){await seed('drive.folder.create',{name:'Incoming review '+Date.now().toString().slice(-5)});console.log('Independent session created folder');return}
 if(command==='seed-notice'){const item=await seed('notifications.notification.test',{});record('notice.tmp',item.notification);return}
 if(command==='verify'){console.log('Server files',(await seed('drive.file.search',{})).files.map(v=>v.name));return}
 if(command.startsWith('decline-rename ')){
  const id=command.split(' ')[1]
  if(!/^[a-z0-9-]{16,64}$/i.test(id))throw Error('Invalid ID')
  let decider
  for(const candidate of [reader,owner]){
   const review=await capability('workspace.request.get',{id},candidate)
   console.log('File review',review.status,review.body.state,review.body.capability,review.body.mayDecide)
   if(review.status===200 && review.body.state==='waiting' && review.body.capability==='drive.file.update' && review.body.mayDecide){
    decider=candidate;break
   }
  }
  if(!decider)throw Error('No authorized reviewer')
  if((await seed('workspace.request.decide',{id,decision:'decline'},decider)).state!=='declined')throw Error('Decline failed')
  record('decision.tmp',id);console.log('Owner declined file update');return
 }
 if(command.startsWith('review-delete ') || command.startsWith('review-chat ') || command.startsWith('review-calendar ')){
  const [kind,id]=command.split(' ')
  const operation=kind==='review-delete'?'todos.item.delete':kind==='review-chat'?'chat.message.send':'calendar.event.create'
  if(!/^[a-z0-9-]{16,64}$/i.test(id))throw Error('Invalid ID')
  const review=await seed('workspace.request.get',{id})
  if(review.state!=='waiting'||review.capability!==operation||!review.mayDecide)throw Error('Wrong decision')
  if((await seed('workspace.request.decide',{id,decision:'approve'})).state!=='approved')throw Error('Decision failed')
  record('decision.tmp',id);console.log('Owner approved',operation);return
 }
 const url=new URL(command)
 if(url.origin!=='http://127.0.0.1:4999'||url.pathname!=='/workspace-api/oauth/authorize')throw Error('Invalid test URL')
 const req=Object.fromEntries(url.searchParams)
 if(req.redirect_uri!=='io.openworkspace.android.debug://oauth/callback'||req.scope!=='read write')throw Error('Wrong client')
 if((await call('GET',url.pathname+url.search)).status!==302)throw Error('Authorize failed')
 const decision=await approval(req,owner)
 const result=await call('POST','/workspace-api/oauth/consent',decision,owner)
 if(result.status!==200||!result.body.redirect)throw Error('Consent failed')
 record('callback.tmp',result.body.redirect)
 console.log('Owner approved test client')
 }catch(e){console.log('Fixture error',e.name)}
 finally{active=false}
},300)
