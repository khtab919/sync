'use strict';
// Render the actual Django WebView template and its shipped JS/CSS. All room
// participants, media and balances are synthetic; gift POSTs are intercepted.
const {chromium}=require('playwright');
const {execFileSync}=require('node:child_process');
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..');
const fixture=JSON.parse(execFileSync(process.env.TEST_PYTHON||'python',['-c',`import django,json,importlib;django.setup()
from django.template.loader import render_to_string
config={'id':'gift-gallery-qa','owner':False,'ownerName':'مضيف تجريبي','ownerId':1,'ownerPublicId':'58321','userId':2,'userName':'زائر تجريبي','mode':'video','maxSpeakers':9,'title':'غرفة تصميم','gifts':True,'private':False}
items=importlib.import_module('core.migrations.0036_luxury_gift_catalog').GIFT_ITEMS
catalog=[dict(code=c,name=n,symbol=s,price_cents=p,effect=e,category='luxury' if e=='depth' else e,icon_url='/static/core/gifts/icons/'+c+'.webp') for c,n,s,p,e in items]
print(json.dumps(dict(html=render_to_string('core/live_room.html',{'config':config,'nonce':'qa','theme':'dark'}),catalog=catalog)))`],{cwd:root,env:{...process.env,DJANGO_SETTINGS_MODULE:'config.settings',DJANGO_SECRET_KEY:'test-only',POSTGRES_PASSWORD:'test-only',LAYALI_TESTING:'1'},encoding:'utf8'}));
const html=fixture.html.replace(/<script src="[^\"]+"><\/script>/g,'');
const staticDir=path.join(root,'core/static/core');
const cssFiles=['live-stage.css','gift-cinema.css','relaxia-voice-royal.css','room-moderation-ui.css','royal-room.css','relaxia-audience.css'];
const js=fs.readFileSync(path.join(staticDir,'live-stage.js'),'utf8').replace("connect().catch(e=>{message(e);if(e.name!=='MediaFailure')reconnect()});",'').replaceAll('if(!polling){polling=true;poll()}','');
const nativeRepair=fs.readFileSync(path.resolve(root,'../app/src/main/java/com/example/ui/screens/LiveControlsRecovery.kt'),'utf8').split('\"\"\"')[1];
assert.ok(nativeRepair.includes('relaxia-native-live-controls-repair'));
const iconDir=path.join(staticDir,'gifts/icons');
(async()=>{
 const browser=await chromium.launch({headless:true,...(process.env.CAPTURE_CHROMIUM?{executablePath:process.env.CAPTURE_CHROMIUM}:{}),args:['--no-sandbox','--disable-dev-shm-usage']});
 try{
  for(const [width,height] of [[320,640],[360,820],[430,820]]){
   const page=await browser.newPage({viewport:{width,height},deviceScaleFactor:1});
   page.setDefaultTimeout(6000);
   await page.addInitScript(()=>window.relaxiaStageLoaded=true);
   await page.route('https://room.test/**',route=>{
    const u=new URL(route.request().url());
    if(u.pathname==='/')return route.fulfill({contentType:'text/html',body:html});
    if(u.pathname.startsWith('/static/core/')&&cssFiles.includes(path.basename(u.pathname)))return route.fulfill({contentType:'text/css',body:fs.readFileSync(path.join(staticDir,path.basename(u.pathname)))});
    if(u.pathname==='/qa/host.webp'&&process.env.GIFT_QA_PORTRAIT&&fs.existsSync(process.env.GIFT_QA_PORTRAIT))return route.fulfill({contentType:'image/webp',body:fs.readFileSync(process.env.GIFT_QA_PORTRAIT)});
    if(/^\/static\/core\/gifts\/icons\/gift_[a-z_]+\.webp$/.test(u.pathname)){
     const f=path.join(iconDir,path.basename(u.pathname));if(fs.existsSync(f))return route.fulfill({contentType:'image/webp',body:fs.readFileSync(f)});
    }
    return route.fulfill({status:404,body:''});
   });
   await page.goto('https://room.test/');
   assert.equal(await page.locator('link[href*=royal4-gift-gallery-approved]').count(),1,'server marks new authoritative sheet layout for signed APK');
   await page.evaluate(()=>{window.LivekitClient={Room:{},RoomEvent:{},Track:{},ConnectionState:{Connected:'connected'}};window.RelaxiaMedia={}});
   await page.addScriptTag({content:fs.readFileSync(path.join(staticDir,'gift-cinema.js'),'utf8')});await page.addScriptTag({content:js});
   assert.equal(await page.evaluate(nativeRepair),'repaired','apply the exact native WebView compatibility script');
   await page.evaluate(({catalog,portrait})=>{
    window.sent=[];room={state:'connected',localParticipant:{}};
    const result={status:'active',mode:'video',max_speakers:9,server_time:new Date().toISOString(),speakers:[{identity:'host-1',user_id:1,name:'مضيف تجريبي',owner:true,mode:'video',avatar_url:''}],participants_visible:[],comments:[],gift_events:[],gift_catalog:catalog,available_coins:1260,viewers:127,can_publish:false};
    window.qaRoom=result;api=async action=>{if(action)sent.push(action);return {...qaRoom}};drawState(result);$('connection').classList.add('is-ready');$('video').hidden=false;
    if(portrait){$('video').style.backgroundImage='url(https://room.test/qa/host.webp)';$('video').style.backgroundSize='cover';$('video').style.backgroundPosition='center top'}
    else $('video').style.background='linear-gradient(140deg,#657789,#334561,#152339)';
    giftSheet();
   },{catalog:fixture.catalog,portrait:!!process.env.GIFT_QA_PORTRAIT});
   await page.waitForFunction(()=>Array.from(document.querySelectorAll('.gift-card')).slice(0,12).every(card=>card.querySelector('img')?.naturalWidth>0));
   const layout=await page.locator('.gift-grid').evaluate(grid=>{
    const bounds=grid.getBoundingClientRect(),sheet=document.getElementById('sheet').getBoundingClientRect(),footer=document.querySelector('.gift-bottom').getBoundingClientRect();
    const cards=Array.from(grid.children).map(el=>el.getBoundingClientRect());
    return {columns:getComputedStyle(grid).gridTemplateColumns.trim().split(/\s+/).length,sheetTop:sheet.top,sheetBottom:sheet.bottom,sheetHeight:sheet.height,gridTop:bounds.top,gridBottom:bounds.bottom,footerTop:footer.top,footerBottom:footer.bottom,thirdBottom:cards[11].bottom,cardsFit:cards.every(c=>c.left>=bounds.left-1&&c.right<=bounds.right+1),xOverflow:grid.scrollWidth-grid.clientWidth,scroll:grid.scrollHeight-grid.clientHeight,background:getComputedStyle(document.getElementById('sheet')).backgroundColor,blur:getComputedStyle(document.getElementById('sheet'),'::backdrop').backdropFilter};
   });
   assert.equal(layout.columns,4);assert.ok(layout.cardsFit&&layout.xOverflow<=1,'no clipped columns '+JSON.stringify(layout));
   assert.ok(layout.sheetTop>=height*.35&&layout.sheetBottom<=height+2,'live video upper region remains visible '+JSON.stringify(layout));
   assert.ok(layout.thirdBottom<=layout.gridBottom+1,'three complete rows fit '+JSON.stringify(layout));
   assert.ok(layout.footerTop>=layout.gridBottom-1&&layout.footerBottom<=layout.sheetBottom+1,'bottom filters/balance visible '+JSON.stringify(layout));
   assert.equal(layout.background,'rgb(19, 24, 39)');assert.equal(layout.blur,'none');
   const head=await page.evaluate(()=>Object.fromEntries(['exit','viewers','profile'].map(id=>[id,document.getElementById(id).getBoundingClientRect().left])));
   assert.ok(head.exit<head.viewers&&head.viewers<head.profile,'actual close, viewer and host capsules arranged as approved');
   assert.equal(await page.locator('.gift-selection').isVisible(),false);
   assert.equal(await page.locator('#giftBalance').innerText(),'الرصيد 1,260');
   assert.equal(await page.locator('.gift-card').count(),fixture.catalog.length);
   assert.equal(await page.evaluate(()=>sent.length),0);
   if(process.env.LIVE_PREVIEW_DIR){fs.mkdirSync(process.env.LIVE_PREVIEW_DIR,{recursive:true});await page.screenshot({path:path.join(process.env.LIVE_PREVIEW_DIR,`approved-gift-gallery-${width}.png`)})}
   await page.locator('[data-gift-code=gift_clap]').click();assert.equal(await page.locator('.gift-selection').isVisible(),true);
   assert.equal(await page.locator('.gift-target-summary').innerText(),'إلى مضيف تجريبي');
   await page.getByRole('button',{name:'×10',exact:true}).click();
   assert.equal(await page.evaluate(()=>sent.length),0,'selection and combo never send');
   await page.locator('.gift-send').click();assert.equal(await page.evaluate(()=>sent.length),0,'first click review only');
   assert.equal(await page.locator('.gift-send').innerText(),'إرسال الآن');
   await page.locator('.gift-send').click();
   const calls=await page.evaluate(()=>sent.filter(x=>x.action==='gift'));assert.equal(calls.length,1);assert.equal(calls[0].gift_code,'gift_clap');assert.equal(calls[0].price_cents,10);assert.equal(calls[0].combo_count,10);assert.equal(calls[0].recipient_id,1);assert.equal(calls[0].confirmed,true);assert.ok(calls[0].request_key);
   await page.evaluate(()=>{config.userId=1;qaRoom.speakers=[qaRoom.speakers[0],{identity:'guest-3',user_id:3,name:'ضيف تجريبي',mode:'audio'}];drawState(qaRoom);giftSheet()});
   await page.locator('[data-gift-code=gift_clap]').click();assert.equal(await page.locator('.gift-send').isDisabled(),true,'host cannot gift self');
   await page.locator('.gift-recipient-toggle').click();await page.locator('.gift-recipient-select').selectOption('3');assert.equal(await page.locator('.gift-send').isEnabled(),true);
   await page.evaluate(()=>{qaRoom.speakers=qaRoom.speakers.slice(0,1);drawState(qaRoom)});assert.equal(await page.locator('.gift-send').isDisabled(),true,'departed explicit recipient is neither redirected nor charged');
   assert.equal(await page.evaluate(()=>sent.filter(x=>x.action==='gift').length),1);await page.locator('#closeSheet').click();
   await page.evaluate(()=>giftSheet());await page.getByRole('button',{name:'فاخرة',exact:true}).click();
   await page.locator('[data-gift-code=gift_blue_whale]').scrollIntoViewIfNeeded();
   await page.waitForFunction(()=>document.querySelector('[data-gift-code=gift_blue_whale] .gift-medallion')?.textContent==='الصورة غير متاحة');
   assert.equal(await page.locator('[data-gift-code=gift_blue_whale] img').count(),0,'missing art not broken image or emoji');await page.close();
   console.log(`PASS ${width}x${height}: actual template, 4×3 visible illustrated gallery, lower sheet, bottom balance/filter, two-step exact mock gift price/recipient`);
  }
 }finally{await browser.close()}
})().catch(error=>{console.error(error);process.exitCode=1});
