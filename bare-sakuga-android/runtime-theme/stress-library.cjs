const fs=require('fs');
const path=require('path');
const http=require('http');
const assert=require('assert/strict');
const {chromium}=require('playwright');
const root=path.resolve(process.argv[2]);
const m=JSON.parse(fs.readFileSync(path.join(root,'manifest.json'),'utf8'));
assert.equal(m.components.length,30);
const server=http.createServer((req,res)=>{
  try{
    const rel=decodeURIComponent(new URL(req.url,'http://127.0.0.1').pathname).replace(/^\/+/,'');
    const file=path.resolve(root,rel);
    if(!file.startsWith(root+path.sep)||!fs.statSync(file).isFile()){res.writeHead(404).end();return;}
    const ext=path.extname(file);
    res.writeHead(200,{'Content-Type':ext==='.js'?'application/javascript':ext==='.css'?'text/css':'text/html'});
    res.end(fs.readFileSync(file));
  }catch(e){res.writeHead(404).end();}
});
const delay=ms=>new Promise(r=>setTimeout(r,ms));
(async()=>{
 await new Promise(r=>server.listen(0,'127.0.0.1',r));
 const origin='http://127.0.0.1:'+server.address().port;
 const browser=await chromium.launch({executablePath:process.env.CHROME_BIN||'/usr/bin/google-chrome',headless:true,args:['--no-sandbox','--disable-dev-shm-usage']});
 try{
  let pages=0,interactions=0;
  const cases=[];
  for(const night of [0,1])for(const glass of [0,1])for(const c of m.components)cases.push({night,glass,c});
  // Four independent workers; no more than four components mounted at once.
  let cursor=0;
  const reports=[];
  async function worker(){
   const ctx=await browser.newContext({viewport:{width:430,height:820},deviceScaleFactor:1,isMobile:true,hasTouch:true});
   try{
    await ctx.grantPermissions(['clipboard-read','clipboard-write'],{origin});
    await ctx.route('**/*',r=>r.request().url().startsWith(origin+'/')?r.continue():r.abort());
    for(;;){
     const i=cursor++;if(i>=cases.length)break;
     const {night,glass,c}=cases[i];
     const page=await ctx.newPage(),errors=[];
     page.on('pageerror',e=>errors.push(String(e)));
     try{
      await page.goto(origin+'/'+c.name+'/index.html?night='+night+'&glass='+glass,{waitUntil:'load'});
      await page.waitForFunction(()=>{let el=document.querySelector('#el');return !!(el&&el.shadowRoot&&el.shadowRoot.children.length);});
      const info=await page.evaluate(()=>{
       const el=document.querySelector('#el');
       return {tag:el.localName,registered:!!customElements.get(el.localName),
         glass:document.documentElement.dataset.glass,night:document.documentElement.dataset.night};
      });
      assert(info.registered, c.name+' undefined');
      assert.equal(info.glass,String(glass));assert.equal(info.night,String(night));
      // Real pointer/keyboard interaction on the actual original shadow controls.
      let acted=0;
      const controls=page.locator('#el').locator('button:visible,input:visible,[role="button"]:visible,[role="slider"]:visible,[role="tab"]:visible,[tabindex="0"]:visible');
      for(let turn=0;turn<4;turn++){
       const n=await controls.count();
       let target=n?controls.nth(turn%n):page.locator('#el');
       try{
        if(await target.isEnabled({timeout:400})){
         await target.click({timeout:1100});acted++;
         if(c.name==='input'||c.name==='otp'||c.name==='composer')await page.keyboard.type('1234',{delay:5});
        }
       }catch(e){
        if(!String(e).includes('Timeout')&&!String(e).includes('not attached'))throw e;
       }
       await page.waitForTimeout(70);
       await page.keyboard.press('Escape');
      }
      // Drive original supported public APIs on real components. These are
      // examples, not simulated success callbacks on native browser actions.
      const drives=await page.evaluate(async name=>{
       const el=document.querySelector('#el');
       const api={progress:['set',[.73]],toast:['show',['Motion test']],
          'agent-status':['runTurn',[]],'pull-refresh':['simulatePull',[]],
          dialog:['open',[]],dial:['simulateOverdrive',[]],
          'notify-stack':['incoming',['Motion test']],button:['done',[]]};
       if(!api[name])return 0;
       const [method,args]=api[name];
       if(typeof el[method]!=='function')throw new Error('Missing original API '+name+'.'+method);
       el[method](...args);return 1;
      },c.name);
      acted+=drives;
      if(acted===0){
       const box=await page.locator('#el').boundingBox();
       if(box&&box.width>4&&box.height>4){
        await page.mouse.move(box.x+box.width/2,box.y+box.height/2);
        await page.mouse.down();await page.mouse.move(box.x+box.width*.7,box.y+box.height*.65,{steps:5});await page.mouse.up();acted++;
       }
      }
      await page.waitForTimeout(160);
      await page.emulateMedia({reducedMotion:'reduce'});
      await page.waitForTimeout(50);
      assert.equal(errors.length,0,c.name+' '+night+'/'+glass+': '+errors.join('\n'));
      assert(acted>0,c.name+' no exercised input');
      pages++;interactions+=acted;reports.push({name:c.name,glass,night,interactions:acted});
     }finally{await page.close();}
    }
   }finally{await ctx.close();}
  }
  await Promise.all(Array.from({length:4},worker));
  assert.equal(pages,120);
  fs.writeFileSync('work/sakuga-library-stress.json',JSON.stringify({pages,interactions,results:reports},null,2));
  console.log('PASS: '+pages+' original component/material/appearance combinations; '+interactions+' pointer, keyboard or original API exercises; no uncaught script errors');
 }finally{await browser.close();server.close();}
})().catch(e=>{console.error(e);server.close();process.exit(1);});
