'use strict';
// Exact Django room template + shipped scripts/styles, only synthetic actors.
// No network calls to application services, no recorded or actual media.
const {chromium}=require('playwright');
const {execFileSync}=require('node:child_process');
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..'),base=process.env.RELAXIA_BASE_BACKEND||root;
function file(name){const candidate=path.join(root,name);return fs.existsSync(candidate)?candidate:path.join(base,name)}
function read(name){return fs.readFileSync(file(name),'utf8')}
const template=file('core/templates/core/live_room.html');
function fixture(mode,owner,theme){
 return execFileSync(process.env.TEST_PYTHON||'python',['-c',`import django,json,sys,pathlib;django.setup()
from django.template import engines
mode,owner,theme=sys.argv[2:]
owner=owner=='true'
config={'id':'settings-qa','owner':owner,'ownerName':'مضيف تجريبي','ownerId':1,'ownerPublicId':'58321','userId':1 if owner else 2,'userName':'مضيف تجريبي' if owner else 'زائر تجريبي','mode':mode,'maxSpeakers':9,'title':'غرفة اختبار','gifts':True,'private':False,'roomAudioEnabled':owner and mode=='audio'}
print(engines['django'].from_string(pathlib.Path(sys.argv[1]).read_text()).render({'config':config,'nonce':'qa','theme':theme}))`,template,mode,String(owner),theme],{cwd:base,env:{...process.env,DJANGO_SETTINGS_MODULE:'config.settings',DJANGO_SECRET_KEY:'test-only',POSTGRES_PASSWORD:'test-only',LAYALI_TESTING:'1'},encoding:'utf8'}).replace(/<script src="[^"]+"><\/script>/g,'')
}
const stageJs=read('core/static/core/live-stage.js').replace("connect().catch(e=>{message(e);if(e.name!=='MediaFailure')reconnect()});",'').replaceAll('if(!polling){polling=true;poll()}','');
const repair=fs.readFileSync(path.resolve(base,'../app/src/main/java/com/example/ui/screens/LiveControlsRecovery.kt'),'utf8').split('"""')[1];
const cssFiles=['live-stage.css','gift-cinema.css','relaxia-voice-royal.css','room-moderation-ui.css','royal-room.css','relaxia-audience.css','room-audio.css','room-settings.css'];
(async()=>{
 const browser=await chromium.launch({headless:true,...(process.env.CAPTURE_CHROMIUM?{executablePath:process.env.CAPTURE_CHROMIUM}:{}),args:['--no-sandbox','--disable-dev-shm-usage']});
 try{
 for(const [width,height] of [[320,640],[360,820],[430,820]]){
  for(const [mode,owner,theme] of [['audio',true,'dark'],['video',true,'light'],['audio',false,'dark']]){
   const page=await browser.newPage({viewport:{width,height},deviceScaleFactor:1});
   page.setDefaultTimeout(6000);
   await page.route('https://room.test/**',route=>{
    const u=new URL(route.request().url());
    if(u.pathname==='/')return route.fulfill({contentType:'text/html',body:fixture(mode,owner,theme)});
    const n=path.basename(u.pathname);
    if(u.pathname.startsWith('/static/core/')&&cssFiles.includes(n))return route.fulfill({contentType:'text/css',body:read('core/static/core/'+n)});
    return route.fulfill({status:404,body:''});
   });
   await page.goto('https://room.test/');
   await page.evaluate(()=>{window.LivekitClient={Room:{},RoomEvent:{},Track:{Source:{ScreenShareAudio:'screen_share_audio',Microphone:'microphone',Camera:'camera'}},ConnectionState:{Connected:'connected'}};window.RelaxiaMedia={};window.LayaliLive={canPickRoomAudio:()=>true};});
   await page.addScriptTag({content:read('core/static/core/gift-cinema.js')});
   await page.addScriptTag({content:read('core/static/core/room-audio.js')});
   await page.addScriptTag({content:stageJs});
   assert.equal(await page.evaluate(repair),'repaired');
   await page.evaluate(({mode,owner})=>{
    window.sent=[];window.calls=[];room={state:'connected',localParticipant:{},remoteParticipants:new Map()};
    if(!owner)room.remoteParticipants.set('host-1',{getTrackPublication:s=>s===Track.Source.ScreenShareAudio?{source:s}:null});
    const result={status:'active',mode,max_speakers:9,server_time:new Date().toISOString(),speakers:[{identity:'host-1',user_id:1,name:'مضيف تجريبي',owner:true,mode,avatar_url:''},{identity:'guest-3',user_id:3,name:'ضيف تجريبي',mode:'audio',avatar_url:''}],participants_visible:[],comments:[],gift_events:[],gift_catalog:[],viewers:3,can_publish:owner,publish_sources:owner?(mode==='audio'?['microphone','screen_share_audio']:['microphone','camera']):[],manage_room:owner};
    state=result;speaking=owner;api=async action=>{if(action)sent.push(action);return {...result}};drawState(result);
    $('connection').classList.add('is-ready');$('video').hidden=false;$('video').style.background='linear-gradient(145deg,#6c879d,#304359,#242a43)';
    // Isolate native/media APIs; the actual settings callbacks must dispatch to
    // the same pre-existing controls. Server actions are intercepted.
    for(const id of ['mute','camera','switch','share'])$(id).onclick=()=>calls.push(id);
    if(!owner){for(const music of [false,true]){const a=document.createElement('audio');a.dataset.liveRemote='1';if(music)a.dataset.roomMusic='1';document.body.append(a)}}
   },{mode,owner});
   await page.locator('#more').click();
   await page.locator('#sheet.room-settings-open').waitFor({state:'visible'});
   const geometry=await page.evaluate(()=>{
     const el=$('sheet'),body=$('sheetBody'),close=$('closeSheet'),r=el.getBoundingClientRect(),b=body.getBoundingClientRect(),c=close.getBoundingClientRect();
     const controls=[...body.querySelectorAll('.room-setting-tool')];
     return {top:r.top,bottom:r.bottom,bg:getComputedStyle(el).backgroundColor,blur:getComputedStyle(el,'::backdrop').backdropFilter,columns:getComputedStyle(body).gridTemplateColumns.trim().split(/\s+/).length,overflow:body.scrollWidth-body.clientWidth,scroll:body.scrollHeight-body.clientHeight,close:c.top>=r.top&&c.bottom<=b.top+1,controls:controls.map(x=>({label:x.innerText,icon:!!x.querySelector('svg[aria-hidden=true]'),h:x.getBoundingClientRect().height,w:x.getBoundingClientRect().width,left:x.getBoundingClientRect().left,right:x.getBoundingClientRect().right}))}
   });
   assert.ok(geometry.top>=height*.35&&geometry.bottom<=height+2,JSON.stringify(geometry));
   assert.equal(geometry.bg,'rgb(19, 24, 39)');assert.equal(geometry.blur,'none');assert.equal(geometry.columns,2);assert.ok(geometry.overflow<=1&&geometry.close);
   assert.ok(geometry.controls.every(x=>x.icon&&x.h>=44&&x.w>=44&&x.left>=0&&x.right<=width+1),'all controls accessible and fit');
   const labels=geometry.controls.map(x=>x.label);
   for(const x of ['المقاعد وطلبات التحدث','إخفاء التعليقات','مشاركة الغرفة','إحصائيات البث','حالة الاتصال','الإبلاغ عن البث'])assert.ok(labels.includes(x),x);
   assert.ok(labels.some(x=>x.includes('أصوات الهدايا')));
   assert.equal(labels.includes('إضافة موسيقى من الهاتف'),owner&&mode==='audio');
   assert.equal(labels.includes('كتم الموسيقى فقط'),!owner);
   assert.equal(labels.includes('كتم ميكروفوني'),owner);
   assert.equal(labels.includes('إيقاف الكاميرا'),owner&&mode==='video');
   assert.equal(labels.includes('تبديل الكاميرا'),owner&&mode==='video');
   assert.equal(labels.some(x=>x.includes('جودة الفيديو')),owner&&mode==='video');
   assert.equal(labels.includes('المشاهدون والمشرفون'),owner);
   assert.equal(labels.includes('منافسة PK'),owner);
   assert.equal(labels.includes('إنهاء البث للجميع'),owner);
   if(process.env.LIVE_PREVIEW_DIR&&owner){fs.mkdirSync(process.env.LIVE_PREVIEW_DIR,{recursive:true});await page.screenshot({path:path.join(process.env.LIVE_PREVIEW_DIR,`compact-settings-${mode}-${width}.png`)})}
   // Lower controls scroll into reach while close stays visible.
   await page.getByRole('button',{name:'الإبلاغ عن البث',exact:true}).scrollIntoViewIfNeeded();
   assert.ok(await page.locator('#closeSheet').isVisible());
   await page.getByRole('button',{name:'الإبلاغ عن البث',exact:true}).click();assert.equal(await page.locator('#sheet.room-settings-open').count(),0);assert.ok(await page.locator('#reportReason').isVisible());await page.locator('#closeSheet').click();
   async function open(){await page.locator('#more').click();await page.locator('#sheet.room-settings-open').waitFor({state:'visible'});}
   await open();await page.getByRole('button',{name:'المقاعد وطلبات التحدث',exact:true}).click();assert.ok((await page.locator('#sheetTitle').innerText()).includes('الضيوف'));await page.locator('#closeSheet').click();
   await open();await page.getByRole('button',{name:'إخفاء التعليقات',exact:true}).click();assert.equal(await page.evaluate(()=>commentsVisible),false);
   await open();await page.getByRole('button',{name:'إظهار التعليقات',exact:true}).click();assert.equal(await page.evaluate(()=>commentsVisible),true);
   if(owner){
    await open();await page.getByRole('button',{name:'كتم ميكروفوني',exact:true}).click();assert.ok((await page.evaluate(()=>calls)).includes('mute'));
    if(mode==='video'){
     await open();await page.getByRole('button',{name:'إيقاف الكاميرا',exact:true}).click();assert.ok((await page.evaluate(()=>calls)).includes('camera'));
     await open();await page.getByRole('button',{name:'تبديل الكاميرا',exact:true}).click();assert.ok((await page.evaluate(()=>calls)).includes('switch'));
     await open();await page.getByRole('button',{name:'جودة الفيديو · 720p',exact:true}).click();assert.ok(await page.getByRole('button',{name:'1080p',exact:true}).isVisible());await page.locator('#closeSheet').click();
    }else{
     await open();await page.getByRole('button',{name:'إضافة موسيقى من الهاتف',exact:true}).click();assert.equal(await page.locator('#sheet.room-settings-open').count(),0);assert.ok(await page.locator('input[type=file][accept="audio/*"]').isVisible());await page.locator('#closeSheet').click();
    }
    await open();await page.getByRole('button',{name:'إنهاء البث للجميع',exact:true}).click();assert.ok(await page.getByRole('button',{name:'تأكيد الإجراء',exact:true}).isVisible());await page.getByRole('button',{name:'إلغاء',exact:true}).click();assert.equal(await page.evaluate(()=>sent.filter(x=>x.action==='end').length),0);
   }else{
    await open();await page.getByRole('button',{name:'كتم الموسيقى فقط',exact:true}).click();assert.equal(await page.evaluate(()=>document.querySelector('audio[data-room-music]').muted&&!document.querySelector('audio[data-live-remote]:not([data-room-music])').muted),true);
    await page.getByRole('button',{name:'تشغيل الموسيقى',exact:true}).click();assert.equal(await page.evaluate(()=>document.querySelector('audio[data-room-music]').muted),false);await page.locator('#closeSheet').click();
   }
   assert.equal(await page.evaluate(()=>sent.length),0,'UI navigation never sends financial or other server actions');
   console.log(`PASS ${width}x${height} ${mode} ${owner?'host':'viewer'}: compact sheet, accessible labels/icons, live region, all role controls reachable and preserved`);
   await page.close();
  }
 }
 }finally{await browser.close()}
})().catch(error=>{console.error(error);process.exitCode=1});
