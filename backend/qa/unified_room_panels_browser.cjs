'use strict';
// Actual deployed template + all room scripts with synthetic participants.
// No external requests, real media, accounts, billing, or server actions.
const {chromium}=require('playwright');
const {execFileSync}=require('node:child_process');
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const root=path.resolve(__dirname,'..');
const template=path.join(root,'core/templates/core/live_room.html');
const read=name=>fs.readFileSync(path.join(root,'core/static/core',name),'utf8');
const stage=read('live-stage.js').replace("connect().catch(e=>{message(e);if(e.name!=='MediaFailure')reconnect()});",'').replaceAll('if(!polling){polling=true;poll()}','');
const repair=fs.readFileSync(path.join(root,'../app/src/main/java/com/example/ui/screens/LiveControlsRecovery.kt'),'utf8').split('"""')[1];
const css=['live-stage.css','gift-cinema.css','relaxia-voice-royal.css','room-moderation-ui.css','royal-room.css','relaxia-audience.css','room-audio.css','room-settings.css'];
function fixture(mode,role,theme,restricted=false){
 return execFileSync(process.env.TEST_PYTHON||'python',['-c',`import django,sys;django.setup()
from django.template.loader import render_to_string
mode,role,theme,restricted=sys.argv[1:]; owner=role=='host'; restricted=restricted=='true'
config={'id':'unified-qa','owner':owner,'ownerName':'مضيف تجريبي','ownerId':1,'ownerPublicId':'58321','userId':1 if owner else 2,'userName':'مستخدم تجريبي','mode':mode,'maxSpeakers':9,'title':'غرفة اختبار','gifts':True,'private':restricted,'roomAudioEnabled':owner and mode=='audio' and not restricted}
print(render_to_string('core/live_room.html',{'config':config,'nonce':'qa','theme':theme}))`,mode,role,theme,String(restricted)],{cwd:root,env:{...process.env,DJANGO_SETTINGS_MODULE:'config.settings',DJANGO_SECRET_KEY:'test-only',POSTGRES_PASSWORD:'test-only',LAYALI_TESTING:'1'},encoding:'utf8'}).replace(/<script src="[^"]+"><\/script>/g,'');
}
async function setup(browser,width,height,mode,role,theme,restricted=false){
 const page=await browser.newPage({viewport:{width,height},deviceScaleFactor:1});page.setDefaultTimeout(8000);
 const html=fixture(mode,role,theme,restricted);
 await page.addInitScript(()=>window.relaxiaStageLoaded=true);
 await page.route('https://room.test/**',route=>{
   const u=new URL(route.request().url());
   if(u.pathname==='/')return route.fulfill({contentType:'text/html',body:html});
   const n=path.basename(u.pathname);
   if(u.pathname.startsWith('/static/core/')&&css.includes(n))return route.fulfill({contentType:'text/css',body:read(n)});
   return route.fulfill({status:404,body:''});
 });
 await page.goto('https://room.test/');
 await page.evaluate(()=>{window.LivekitClient={Room:{},RoomEvent:{},Track:{Source:{ScreenShareAudio:'screen_share_audio',Microphone:'microphone',Camera:'camera'}},ConnectionState:{Connected:'connected'}};window.RelaxiaMedia={};window.LayaliLive={canPickRoomAudio:()=>true,canOpenProfile:()=>false,messageMember:()=>{}}});
 for(const name of ['gift-cinema.js','room-audio.js'])await page.addScriptTag({content:read(name)});
 await page.addScriptTag({content:stage});
 for(const name of ['room-moderation-ui.js','relaxia-audience.js'])await page.addScriptTag({content:read(name)});
 assert.equal(await page.evaluate(repair),'repaired');
 await page.evaluate(({mode,role,restricted})=>{
   const owner=role==='host';
   window.sent=[];room={state:'connected',localParticipant:{},remoteParticipants:new Map()};
   if(role!=='host')room.remoteParticipants.set('host-1',{getTrackPublication:s=>s==='screen_share_audio'?{source:s}:null});
   const host={identity:'host-1',user_id:1,name:'مضيف تجريبي',owner:true,mode,avatar_url:'',level:12,public_id:'58321'};
   const member={identity:'guest-3',user_id:3,name:'ضيف تجريبي',mode:'audio',avatar_url:'',level:4,connected:true,public_id:'43210'};
   const viewer={user_id:4,name:'مشاهد تجريبي',connected:true,public_id:'12345'};
   const result={status:'active',mode,max_speakers:9,server_time:new Date().toISOString(),speakers:[host,member],participants_visible:[member,viewer],participants:[member,viewer],comments:[{...member,id:7,text:'رسالة اختبار'}],gift_events:[],gift_catalog:[],viewers:3,can_publish:owner,publish_sources:owner?(mode==='audio'?(restricted?['microphone']:['microphone','screen_share_audio']):['microphone','camera']):[],manage_room:role==='host'||role==='moderator',current_role:role,moderator_ids:[],followed_ids:[],seat_requests:[],room_settings:{chat_enabled:true,block_external_links:true,chat_slow_seconds:0,seat_join_mode:'request',room_theme:'royal',locked_seat_numbers:[2],password_protected:restricted}};
   window.qaRoom=result;api=async action=>{if(action){
     if(action.action==='host_followers')return {names:['متابع تجريبي'],next:null};
     sent.push(action);
   }return {...qaRoom}};
   state=result;speaking=owner;window.drawState(result);
   $('connection').classList.add('is-ready');$('video').style.background='linear-gradient(145deg,#657789,#334561,#152339)';
 },{mode,role,restricted});
 return page;
}
async function geometry(page,width,height,kind,id,save=false){
 await page.locator('#sheet.room-sheet-open').waitFor({state:'visible'});
 // Wait for the real resize/visualViewport listener to settle; require the
 // identical geometry afterwards instead of sampling the preceding viewport.
 await page.waitForFunction(({height})=>{const r=document.getElementById('sheet').getBoundingClientRect();return r.top>=height*(height<480?.26:.35)-2&&r.bottom<=height+2},{height},{timeout:3000});
 const g=await page.evaluate(()=>{
  const sheet=$('sheet'),body=$('sheetBody'),head=sheet.querySelector('.sheet-head'),close=$('closeSheet');
  const r=sheet.getBoundingClientRect(),b=body.getBoundingClientRect(),h=head.getBoundingClientRect(),c=close.getBoundingClientRect();
  const controls=[...body.querySelectorAll('button,input:not([type=file]):not([type=checkbox]),textarea,select')].filter(x=>!x.hidden&&getComputedStyle(x).display!=='none');
  return {kind:sheet.dataset.sheetKind,top:r.top,bottom:r.bottom,background:getComputedStyle(sheet).backgroundColor,blur:getComputedStyle(sheet,'::backdrop').backdropFilter,overflow:body.scrollWidth-body.clientWidth,head:h.height,close:c.width>=44&&c.height>=44&&c.top>=r.top&&c.bottom<=b.top+2,controls:controls.map(x=>({text:x.innerText||x.getAttribute('aria-label')||x.tagName,h:x.getBoundingClientRect().height,w:x.getBoundingClientRect().width}))};
 });
 assert.equal(g.kind,kind,id);assert.equal(g.background,'rgb(19, 24, 39)',id);assert.equal(g.blur,'none',id);
 assert.ok(g.top>=height*(height<480?.26:.35)-2&&g.bottom<=height+2,id+' upper stage '+JSON.stringify(g));
 assert.ok(g.overflow<=1&&g.close,id+' geometry '+JSON.stringify(g));
 assert.ok(g.controls.every(c=>c.h>=43&&c.w>=43),id+' touch '+JSON.stringify(g));
 if(save&&process.env.LIVE_PREVIEW_DIR){fs.mkdirSync(process.env.LIVE_PREVIEW_DIR,{recursive:true});await page.screenshot({path:path.join(process.env.LIVE_PREVIEW_DIR,`unified-${id}-${width}.png`)})}
 if(g.controls.length){
  const last=page.locator('#sheetBody button:visible, #sheetBody textarea:visible, #sheetBody select:visible').last();
  if(await last.count()){await last.scrollIntoViewIfNeeded();const b=await last.boundingBox();assert.ok(b&&b.y>=0&&b.y+b.height<=height+2,id+' last actionable row reachable');}
  assert.ok(await page.locator('#closeSheet').isVisible(),id+' close stays visible');
 }
 return g;
}
async function close(page){await page.locator('#closeSheet').click();assert.equal(await page.locator('#sheet').isVisible(),false)}
async function click(page,name){await page.getByRole('button',{name,exact:true}).click()}
async function checkTranscript(browser,w,h,theme){
 const page=await setup(browser,w,h,'audio','viewer',theme);
 await page.evaluate(()=>{
  const host={...qaRoom.speakers[0],selected_frame:110};
  const guest={...qaRoom.speakers[1],selected_frame:150};
  const comments=Array.from({length:36},(_,i)=>({...guest,id:100+i,
    text:i%5===0?'نص تجريبي متعدد الكلمات لاختبار عرض سطر جديد دون انقطاع أو تداخل مع حقل الكتابة':'تعليق تجريبي '+i}));
  qaRoom={...qaRoom,speakers:[host,guest],comments};
  drawState(qaRoom);
 });
 await page.waitForFunction(()=>Math.abs($('messages').scrollHeight-$('messages').clientHeight-$('messages').scrollTop)<2);
 const inspect=()=>page.evaluate(()=>{
  const rect=el=>{const r=el.getBoundingClientRect();return {x:r.x,y:r.y,w:r.width,h:r.height,bottom:r.bottom,right:r.right}};
  const log=$('messages'),last=log.querySelector('.comment-bubble:last-child'),footer=document.querySelector('footer');
  const portraits=[...document.querySelectorAll('#profile .has-ornament,#audioStage .has-ornament,#messages .has-ornament')].slice(0,6).map(el=>{
   const outer=rect(el),face=rect(el.querySelector('.portrait-face')),art=rect(el.querySelector('.portrait-frame'));
   return {outer,face,art};
  });
  return {log:rect(log),last:rect(last),footer:rect(footer),composer:rect($('composer')),
    scroll:log.scrollTop,max:log.scrollHeight-log.clientHeight,portrait:portraits,
    overflow:log.scrollWidth-log.clientWidth,
    row:rect(log.querySelector('[data-comment-id="112"]')),longRow:rect(log.querySelector('[data-comment-id="105"]')),
    bg:getComputedStyle(footer).backgroundColor,seat:getComputedStyle($('audioStage')).display,seatBox:rect($('audioStage')),actionsBox:rect(document.querySelector('footer .quick-actions'))};
 });
 const check=(g,height)=>{
  assert.ok(g.log.bottom<=g.footer.y+1 && g.last.bottom<=g.log.bottom+1 && g.log.bottom<=g.composer.y+1,JSON.stringify(g));
  assert.ok(g.composer.bottom<=height+1 && g.composer.h>=47 && g.overflow<=1,JSON.stringify(g));
  assert.ok(g.row.h<=43,'normal one-line row should be compact '+JSON.stringify(g.row));
  assert.ok(g.longRow.h>=g.row.h && g.longRow.x>=g.log.x-1 && g.longRow.right<=g.log.right+1,'long comment wraps within transcript '+JSON.stringify(g.longRow));
  assert.ok(g.portrait.length>=3,'must test actual header/seat/comments frame');
  for(const {outer,face,art} of g.portrait){
   assert.ok(Math.abs(face.x+face.w/2-outer.x-outer.w/2)<1.6&&Math.abs(face.y+face.h/2-outer.y-outer.h/2)<1.6,JSON.stringify({outer,face}));
   assert.ok(Math.abs(art.w-art.h)<1.5&&art.x>=outer.x-1&&art.y>=outer.y-1&&art.right<=outer.right+1&&art.bottom<=outer.bottom+1,JSON.stringify({outer,art}));
  }
  assert.equal(g.bg,'rgb(17, 36, 66)');
 };
 check(await inspect(),h);
 if(process.env.LIVE_PREVIEW_DIR){fs.mkdirSync(process.env.LIVE_PREVIEW_DIR,{recursive:true});await page.screenshot({path:path.join(process.env.LIVE_PREVIEW_DIR,'transcript-'+theme+'-'+w+'.png')});}
 // Move up to a specific existing ID, then append and truncate near oldest.
 const anchor=await page.evaluate(()=>{
  const log=$('messages'),row=log.querySelector('[data-comment-id="112"]');log.scrollTop+=row.getBoundingClientRect().top-log.getBoundingClientRect().top;
  return row.getBoundingClientRect().top-log.getBoundingClientRect().top;
 });
 await page.evaluate(()=>{qaRoom={...qaRoom,comments:qaRoom.comments.slice(4).concat({...qaRoom.comments[0],id:150,text:'تعليق جديد'})};drawState(qaRoom)});
 await page.waitForTimeout(80);
 const preserved=await page.evaluate(()=>$('messages').querySelector('[data-comment-id="112"]').getBoundingClientRect().top-$('messages').getBoundingClientRect().top);
 assert.ok(Math.abs(preserved-anchor)<2,'older reader anchor '+preserved+' vs '+anchor);
 await page.evaluate(()=>$('messages').scrollTop=$('messages').scrollHeight);
 await page.waitForTimeout(40);
 await page.locator('#text').focus();await page.setViewportSize({width:w,height:400});
 await page.waitForFunction(()=>document.body.classList.contains('ime-open'));
 await page.waitForFunction(()=>Math.abs($('messages').scrollHeight-$('messages').clientHeight-$('messages').scrollTop)<2);
 const ime=await inspect();check(ime,400);
 assert.equal(ime.seat,'grid','IME keeps compact seats accessible');
 assert.ok(ime.seatBox.h>=48&&ime.seatBox.bottom<=ime.log.y+1,'IME seats stay visible above transcript '+JSON.stringify(ime));
 assert.ok(ime.actionsBox.h>=44&&ime.actionsBox.bottom<=400+1&&ime.actionsBox.y>=ime.footer.y,'IME actions stay accessible inside footer '+JSON.stringify(ime));
 if(process.env.LIVE_PREVIEW_DIR)await page.screenshot({path:path.join(process.env.LIVE_PREVIEW_DIR,'transcript-ime-'+theme+'-'+w+'.png')});
 await page.locator('#text').blur();await page.setViewportSize({width:w,height:h});
 await page.waitForFunction(()=>!document.body.classList.contains('ime-open'));
 assert.equal(await page.evaluate(()=>sent.length),0,'synthetic read-only fixture');
 await page.close();console.log('PASS transcript '+theme+' '+w+'x'+h+' compact, viewport, frame geometry, scroll anchor, IME');
}
(async()=>{
 const browser=await chromium.launch({headless:true,...(process.env.CAPTURE_CHROMIUM?{executablePath:process.env.CAPTURE_CHROMIUM}:{}),args:['--no-sandbox','--disable-dev-shm-usage']});
 try{
 for(const [w,h] of [[320,640],[360,820],[430,820]]){
  for(const theme of ['dark','light'])await checkTranscript(browser,w,h,theme);
  for(const [mode,role,theme] of [['audio','host','dark'],['video','host','light'],['audio','viewer','dark'],['video','moderator','dark']]){
   const page=await setup(browser,w,h,mode,role,theme);
   const owner=role==='host',manage=owner||role==='moderator',key=mode+'-'+role;
   const check=(kind,id,save=false)=>geometry(page,w,h,kind,key+'-'+id,save);
   await page.locator('#more').click();await check('settings','settings',true);
   assert.equal(await page.getByRole('button',{name:'إعدادات المضيف والمقاعد والدردشة',exact:true}).count(),owner?1:0);
   await click(page,'المقاعد وطلبات التحدث');await check('members','guests',owner);
   if(!owner)assert.ok(await page.getByRole('button',{name:'طلب الانضمام صوتيًا',exact:true}).count());
   await close(page);
   await page.locator('#viewers').click();await check('audience','viewers',true);
   await page.locator('.audience-search').fill('ضيف');assert.equal(await page.locator('.audience-person').count(),1);
   await page.locator('.audience-person').click();await check('profile','member',true);
   assert.equal(await page.getByRole('button',{name:'طرد من هذا البث',exact:true}).count(),manage?1:0);
   assert.equal(await page.getByRole('button',{name:'تعيين مشرف غرفة',exact:true}).count(),owner?1:0);
   await click(page,'الإبلاغ عن المستخدم');await check('form','report-user',owner);
   assert.ok(await page.getByRole('textbox',{name:'سبب الإبلاغ'}).isVisible());
   // Simulate reduced WebView height while typing; preserve scroll and close.
   await page.getByRole('textbox',{name:'سبب الإبلاغ'}).focus();await page.setViewportSize({width:w,height:400});await geometry(page,w,400,'form',key+'-ime');
   await page.setViewportSize({width:w,height:h});await close(page);
   await page.locator('#profile').click();await check('profile','host-profile',false);await close(page);
   await page.locator('#more').click();await click(page,'الإبلاغ عن البث');await check('form','report-broadcast',owner);await click(page,'إلغاء');
   await page.locator('#more').click();await click(page,'إحصائيات البث');await check('info','stats',owner);await close(page);
   await page.locator('#more').click();await click(page,'حالة الاتصال');await check('info','connection',owner);await close(page);
   await page.evaluate(()=>$('emojiBtn').click());await check('emoji','emoji',owner);assert.equal(await page.locator('#sheetBody button').count(),12);await close(page);
   if(mode==='audio'){await page.locator('#roomReact').click();await check('actions','react',owner);await close(page)}
   if(manage){
    await page.locator('.comment-actions').click();await check('moderation','comment',owner);
    await click(page,'حذف التعليق');await check('confirm','comment-confirm',owner);await click(page,'إلغاء');
   }
   if(owner){
     await page.locator('#more').click();await click(page,'إعدادات المضيف والمقاعد والدردشة');await check('form','room-privacy-chat-seats',true);
     assert.ok(await page.getByRole('textbox',{name:'كلمة مرور الغرفة'}).count()||await page.locator('input[type=password]').count());
     assert.equal(await page.locator('#sheetBody>label select').evaluateAll(els=>els.every(el=>el.getBoundingClientRect().width>=el.parentElement.getBoundingClientRect().width-2)),true,'host form selects span their field');await close(page);
     await page.locator('#more').click();await click(page,'منافسة PK');await check('form','pk',true);
     assert.ok(await page.getByRole('combobox',{name:'مدة المنافسة'}).count());await close(page);
     if(mode==='video'){
       await page.locator('#more').click();await click(page,'جودة الفيديو · 720p');await check('choices','quality',true);await close(page);
     }else{
       await page.locator('#follow').click();await check('members','followers',true);assert.ok(await page.getByText('متابع تجريبي',{exact:true}).count());await close(page);
       await page.locator('#more').click();await click(page,'إضافة موسيقى من الهاتف');await check('music','music',true);
       const pick=page.getByRole('button',{name:'فتح مكتبة الهاتف أو اختيار مقطع',exact:true});assert.equal(await pick.isDisabled(),true);
       await page.getByRole('checkbox').check();assert.equal(await pick.isEnabled(),true);
       const rights=await page.locator('.music-rights').evaluate(el=>({display:getComputedStyle(el).display,dir:getComputedStyle(el).flexDirection,h:el.getBoundingClientRect().height}));assert.equal(rights.display,'flex');assert.equal(rights.dir,'row');assert.ok(rights.h>=44);
       if(process.env.LIVE_PREVIEW_DIR)await page.screenshot({path:path.join(process.env.LIVE_PREVIEW_DIR,'unified-'+key+'-music-enabled-'+w+'.png')});
       await page.locator('input[type=file]').setInputFiles({name:'qa-tone.wav',mimeType:'audio/wav',buffer:Buffer.from('RIFF test only')});
       assert.ok(await page.getByText('qa-tone.wav',{exact:true}).count());assert.equal(await page.getByRole('button',{name:'تشغيل',exact:true}).isEnabled(),true);
       // Selection alone never starts publishing: refresh after switching must
       // not overwrite unrelated sheet content or alter selected playback state.
       await close(page);await page.locator('#viewers').click();await page.evaluate(()=>roomMusic.refresh());assert.ok(await page.locator('.audience-search').count());await close(page);
     }
     await page.locator('#exit').click();await check('confirm','end',true);await click(page,'إلغاء');
   }else{
     await page.evaluate(()=>RelaxiaRoomModeration.roomSettings());assert.equal(await page.locator('#sheet').isVisible(),false);
   }
   await page.evaluate(()=>giftSheet());assert.ok(await page.locator('#sheet.gift-store-open').isVisible());assert.equal(await page.locator('#sheet.room-sheet-open').count(),0);await close(page);
   assert.equal(await page.evaluate(()=>sent.length),0,'navigation and cancel-only QA never sends application actions');
   await page.close();console.log(`PASS unified ${w}x${h} ${key}: actual sheets and role restrictions, lower stage, touch, scroll, cancel, reduced viewport`);
  }
  const restricted=await setup(browser,w,h,'audio','host','dark',true);
  await restricted.locator('#more').click();assert.equal(await restricted.getByRole('button',{name:'إضافة موسيقى من الهاتف',exact:true}).count(),0);
  await restricted.evaluate(()=>{state.room_audio_status='free_public_required'});
  await click(restricted,'موسيقى الغرفة · التحقق من الإتاحة');
  assert.ok(await restricted.getByText('الموسيقى متاحة لصاحب الغرفة الصوتية المجانية والعامة وغير المقفلة فقط.',{exact:true}).isVisible());
  assert.equal(await restricted.locator('input[type=file]').count(),0);await restricted.close();
  if(w===320){
   const direct=await setup(browser,w,h,'audio','host','dark');
   // New app bridge capability: one explicit quick-control tap opens the
   // real chooser event; no rights checkbox is needed just to browse.
   await direct.evaluate(()=>window.LayaliLive.canBrowseRoomAudio=()=>true);
   const [firstPicker]=await Promise.all([direct.waitForEvent('filechooser'),direct.locator('#roomMusic').click()]);
   assert.equal(await direct.evaluate(()=>window.relaxiaRoomAudioDirectLibraryV1),true);
   assert.equal(await direct.getByRole('checkbox',{name:'أؤكد أن لدي حق بث الملف المختار'}).count(),0);
   assert.equal(await direct.getByRole('button',{name:'تشغيل',exact:true}).isDisabled(),true);
   await firstPicker.setFiles({name:'synthetic-direct-a.wav',mimeType:'audio/wav',buffer:Buffer.from('synthetic selection only')});
   const rights=direct.getByRole('checkbox',{name:'أؤكد أن لدي حق بث الملف المختار'});
   assert.equal(await rights.isChecked(),false);
   assert.equal(await direct.getByRole('button',{name:'تشغيل',exact:true}).isDisabled(),true);
   await rights.check();assert.equal(await direct.getByRole('button',{name:'تشغيل',exact:true}).isEnabled(),true);
   const [secondPicker]=await Promise.all([direct.waitForEvent('filechooser'),direct.getByRole('button',{name:'فتح مكتبة الموسيقى',exact:true}).click()]);
   await secondPicker.setFiles({name:'synthetic-direct-b.wav',mimeType:'audio/wav',buffer:Buffer.from('synthetic other selection only')});
   assert.equal(await rights.isChecked(),false,'new track must have independent rights confirmation');
   assert.equal(await direct.getByRole('button',{name:'تشغيل',exact:true}).isDisabled(),true);
   assert.equal(await direct.evaluate(()=>sent.length),0,'browsing does not publish or send any action');
   await close(direct);await direct.close();
  }
 }
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
