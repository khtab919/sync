'use strict';
// Exact paired backend and Android sources are supplied by the review workflow.
// Synthetic accounts, no network requests or media capture.
const {chromium}=require('playwright');
const {execFileSync}=require('node:child_process');
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const backend=path.resolve(process.env.RELAXIA_AUDIT_BACKEND);
const before=path.resolve(process.env.RELAXIA_AUDIT_BEFORE_ANDROID);
const after=path.resolve(__dirname,'..');
const repair=root=>fs.readFileSync(path.join(root,'app/src/main/java/com/example/ui/screens/LiveControlsRecovery.kt'),'utf8').split('"""')[1];
const read=name=>fs.readFileSync(path.join(backend,'core/static/core',name),'utf8');
const stage=read('live-stage.js').replace("connect().catch(e=>{message(e);if(e.name!=='MediaFailure')reconnect()});",'').replaceAll('if(!polling){polling=true;poll()}','');
const css=['live-stage.css','gift-cinema.css','relaxia-voice-royal.css','room-moderation-ui.css','royal-room.css','relaxia-audience.css','room-audio.css','room-settings.css'];
function fixture(theme){
 return execFileSync(process.env.TEST_PYTHON||'python',['-c',`import django,sys;django.setup()
from django.template.loader import render_to_string
config={'id':'synthetic-only','owner':False,'ownerName':'مضيف تجريبي','ownerId':1,'ownerPublicId':'58321','userId':2,'userName':'مستخدم تجريبي','mode':'audio','maxSpeakers':9,'title':'غرفة اختبار','gifts':True,'private':False,'roomAudioEnabled':False}
print(render_to_string('core/live_room.html',{'config':config,'nonce':'qa','theme':sys.argv[1]}))`,theme],{cwd:backend,env:{...process.env,DJANGO_SETTINGS_MODULE:'config.settings',DJANGO_SECRET_KEY:'synthetic-only',POSTGRES_PASSWORD:'synthetic-only',LAYALI_TESTING:'1'},encoding:'utf8'})
 // Retain exact modern asset tags for the native capability check; load real
 // scripts manually after the synthetic SDK is installed, never contact SFU.
 .replace(/<script src="([^"]+)"><\/script>/g,'<script type="application/json" src="$1"></script>');
}
async function setup(browser,w,h,theme,version){
 const page=await browser.newPage({viewport:{width:w,height:h},deviceScaleFactor:1});
 const html=fixture(theme);
 await page.route('**/*',route=>{
  const u=new URL(route.request().url());
  if(u.origin!=='https://room.test')return route.abort();
  if(u.pathname==='/')return route.fulfill({contentType:'text/html',body:html});
  const n=path.basename(u.pathname);
  if(u.pathname.startsWith('/static/core/')&&css.includes(n))return route.fulfill({contentType:'text/css',body:read(n)});
  return route.fulfill({status:404,body:''});
 });
 await page.goto('https://room.test/');
 await page.evaluate(()=>{window.LivekitClient={Room:{},RoomEvent:{},Track:{Source:{ScreenShareAudio:'screen_share_audio',Microphone:'microphone',Camera:'camera'}},ConnectionState:{Connected:'connected'}};window.RelaxiaMedia={};window.LayaliLive={canPickRoomAudio:()=>false,canOpenProfile:()=>false,messageMember:()=>{}}});
 for(const name of ['gift-cinema.js','room-audio.js'])await page.addScriptTag({content:read(name)});
 await page.addScriptTag({content:stage});
 for(const name of ['room-moderation-ui.js','relaxia-audience.js'])await page.addScriptTag({content:read(name)});
 const result=await page.evaluate(repair(version==='before'?before:after));
 assert.equal(result,version==='before'?'repaired':'modern-layout');
 await page.evaluate(()=>{
  window.sent=[];room={state:'connected',localParticipant:{},remoteParticipants:new Map()};
  const host={identity:'host-1',user_id:1,name:'مضيف تجريبي',owner:true,mode:'audio',avatar_url:'',level:12,public_id:'58321'};
  const member={identity:'guest-3',user_id:3,name:'ضيف تجريبي',mode:'audio',avatar_url:'',level:4,connected:true,public_id:'43210'};
  const comments=Array.from({length:36},(_,i)=>({...member,id:100+i,text:i%5===0?'نص تجريبي متعدد الكلمات لاختبار عرض سطر جديد دون تداخل':'تعليق تجريبي '+i}));
  const stateFixture={status:'active',mode:'audio',max_speakers:9,server_time:new Date().toISOString(),speakers:[host,member],participants:[member],participants_visible:[member],comments,gift_events:[],gift_catalog:[],viewers:3,can_publish:false,publish_sources:[],manage_room:false,current_role:'viewer',moderator_ids:[],followed_ids:[],seat_requests:[],room_settings:{chat_enabled:true,block_external_links:true,chat_slow_seconds:0,seat_join_mode:'request',room_theme:'royal',locked_seat_numbers:[2],password_protected:false}};
  window.qaRoom=stateFixture;api=async action=>{if(action)sent.push(action);return qaRoom};
  window.drawState(stateFixture);$('connection').classList.add('is-ready');
 });
 return page;
}
async function inspect(page){
 return page.evaluate(()=>{
  const rect=el=>{let r=el.getBoundingClientRect();return {top:r.top,bottom:r.bottom,height:r.height,width:r.width}};
  const log=$('messages'),footer=document.querySelector('footer'),seats=$('audioStage'),actions=document.querySelector('footer .quick-actions');
  return {legacyStyle:!!$('relaxia-native-live-controls-repair'),legacyKeyboard:!!window.relaxiaLiveKeyboardFixAttached,
   focusOutline:getComputedStyle($('composer')).outlineWidth,chatFocused:document.body.classList.contains('chat-focused'),ime:document.body.classList.contains('ime-open'),
   seats:rect(seats),log:rect(log),footer:rect(footer),actions:rect(actions),composer:rect($('composer')),
   tail:Math.abs(log.scrollHeight-log.clientHeight-log.scrollTop),calls:sent.length};
 });
}
(async()=>{
 const browser=await chromium.launch({headless:true,args:['--no-sandbox','--disable-dev-shm-usage']});
 try{
  const out=process.env.LIVE_PREVIEW_DIR;fs.mkdirSync(out,{recursive:true});
  for(const [w,h] of [[320,640],[360,820],[430,820]])for(const theme of ['dark','light']){
   for(const version of ['before','after']){
    const p=await setup(browser,w,h,theme,version);
    await p.waitForFunction(()=>Math.abs($('messages').scrollHeight-$('messages').clientHeight-$('messages').scrollTop)<2);
    const normal=await inspect(p);
    await p.screenshot({path:path.join(out,'live-'+version+'-'+theme+'-'+w+'.png')});
    await p.locator('#text').focus();await p.setViewportSize({width:w,height:400});
    await p.waitForFunction(()=>document.body.classList.contains('ime-open'));
    await p.waitForTimeout(120);
    const ime=await inspect(p);
    await p.screenshot({path:path.join(out,'live-ime-'+version+'-'+theme+'-'+w+'.png')});
    if(version==='before'){assert.equal(normal.legacyStyle,true);assert.equal(normal.legacyKeyboard,true)}
    else{
     assert.equal(normal.legacyStyle,false);assert.equal(normal.legacyKeyboard,false);
     assert.equal(ime.chatFocused,false);assert.equal(ime.focusOutline,'2px','visible keyboard focus preserved');assert.ok(ime.seats.height>=48&&ime.seats.bottom<=ime.log.top+1,JSON.stringify(ime));
     assert.ok(ime.log.bottom<=ime.footer.top+1&&ime.composer.height>=47&&ime.composer.bottom<=400+1&&ime.actions.height>=44&&ime.actions.bottom<=400+1,JSON.stringify(ime));
     assert.ok(ime.tail<2,JSON.stringify(ime));
    }
    assert.equal(ime.calls,0);
    console.log(JSON.stringify({w,theme,version,normal,ime}));await p.close();
   }
  }
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
