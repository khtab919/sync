/* Motion-and-sound regression smoke checks. Run: node --test backend/qa/gift_cinema_test.cjs */
'use strict';
const assert=require('node:assert/strict');
const fs=require('node:fs');
const vm=require('node:vm');
const path=require('node:path');
const test=require('node:test');
const crypto=require('node:crypto');

const root=path.resolve(__dirname,'../core/static/core');
const source=fs.readFileSync(path.join(root,'gift-cinema.js'),'utf8');
const stage=fs.readFileSync(path.join(root,'live-stage.js'),'utf8');
const page=fs.readFileSync(path.resolve(__dirname,'../core/templates/core/live_room.html'),'utf8');
const catalog=JSON.parse(fs.readFileSync(path.join(root,'gifts/catalog.json'),'utf8'));

function harness({review=false,optIn=true,reduced=false,audioReject=false}={}){
 const callbacks=[];
 const events=[];
 const canvasEvents=[];
 const mediaEvents=[];
 const canvasContext={
  beginPath(){canvasEvents.push('beginPath')},moveTo(){},
  lineTo(){},closePath(){},fill(){canvasEvents.push('fill')},
  clearRect(){},save(){},restore(){},fillRect(){},
  createRadialGradient(){return{addColorStop(){}}}
 };
 class Audio {
  constructor(){this.currentTime=0;this.sampleRate=8000;this.destination={};this.state='running';}
  createBuffer(){return {getChannelData:()=>new Float32Array(8000*3)}}
  createOscillator(){
   const oscillator={type:'sine',connect(){},start(){events.push(['start',oscillator.type])},stop(){}};
   oscillator.frequency={
    setValueAtTime(freq){events.push(['hz',Math.round(freq)])},
    exponentialRampToValueAtTime(){}
   };
   return oscillator;
  }
  createGain(){return{gain:{
   setValueAtTime(){},exponentialRampToValueAtTime(){}
  },connect(){}}}
  createBufferSource(){return{buffer:null,connect(){},start(){events.push(['noise'])},stop(){}}}
  createBiquadFilter(){return{type:'bandpass',frequency:{value:0},Q:{value:0},connect(){}}}
 }
 class HtmlAudio {
  constructor(){this.events={};this.volume=1;this.src='';this.playing=false}
  addEventListener(name,cb){this.events[name]=cb}
  play(){mediaEvents.push(['play',this.src,this.volume]);this.playing=true;return audioReject?Promise.reject(Error('autoplay')):Promise.resolve()}
  pause(){this.playing=false;mediaEvents.push(['pause',this.src])}
  removeAttribute(k){if(k==='src')this.src=''}
  load(){}
 }
 function element(tag='div'){
  return{
   events:{},hidden:false,src:'',
   addEventListener(name,cb){this.events[name]=cb},dispatch(name){this.events[name]?.()},removeAttribute(k){if(k==='src')this.src=''},
   tagName:tag,children:[],style:{setProperty(){}},isConnected:false,
   className:'',textContent:'',width:0,height:0,attrs:{},
   append(...items){this.children.push(...items);for(const item of items)item.isConnected=true;},
   remove(){this.isConnected=false;this.children=[]},
   setAttribute(k,v){this.attrs[k]=v;},
   getBoundingClientRect(){return{width:180,height:180}},
   getContext(){return canvasContext},
   replaceChildren(...items){this.children=[];this.append(...items)}
  };
 }
 const fakeWindow={
  document:{visibilityState:'visible',createElement:element,events:{},addEventListener(name,cb){this.events[name]=cb}},
  localStorage:{value:optIn?'on':null,getItem(){return this.value},setItem(_key,value){this.value=value}},
  RELAXIA_OPEN_GIFT_REVIEW:review,Audio:HtmlAudio,AudioContext:Audio,
  devicePixelRatio:1,
  matchMedia(){return{matches:reduced}}
 };
 const context={
  window:fakeWindow,performance:{now:()=>0},
  requestAnimationFrame(cb){callbacks.push(cb);return callbacks.length},
  cancelAnimationFrame(){}
 };
 vm.runInNewContext(source,context,{filename:'gift-cinema.js'});
 const engine=fakeWindow.RelaxiaGiftCinema;
 return {engine,events,mediaEvents,canvasEvents,callbacks,element,fakeWindow,
  flushFrame(){const cb=callbacks.shift();assert.ok(cb,'RAF scheduled');cb(300)},
  flushAll(limit=100){for(let i=0;i<limit&&callbacks.length;i++)callbacks.shift()(300)}
 };
}

test('all catalog gifts are animated with procedural 3D geometry; lion/falcon aliases exist',()=>{
 const {engine,canvasEvents,callbacks,element}=harness();
 assert.equal(engine.engine,'procedural-3d');
 assert.equal(engine.codes.length>=21,true);
 assert.equal(engine.resolve('falcon_gold'),'gift_falcon');
 assert.equal(engine.resolve('lion'),'gift_lion');
 assert.equal(engine.resolve('whale'),'gift_blue_whale');
 for(const gift of catalog.gifts){
  const canvas=element('canvas');
  canvas.isConnected=true;
  const before=canvasEvents.length;
  engine.thumbnail(canvas,gift.id);
  const cb=callbacks.shift();assert.ok(cb,'thumbnail queued');
  cb(300);
  assert.ok(canvasEvents.slice(before).includes('fill'),'3D triangles rendered for '+gift.id);
  assert.ok(canvas.width>0&&canvas.height>0,'nonempty pixels for '+gift.id);
 }
});

test('legacy individual sound signatures, explicit preview and persistent opt-in control',()=>{
 const {engine,events,element}=harness();
 assert.equal(engine.soundEnabled(),true);
 const signatures=new Set();
 for(const gift of catalog.gifts){
  const from=events.length;
  engine.previewSound(gift.id);
  const cue=events.slice(from).filter(e=>e[0]==='hz'||e[0]==='noise');
  assert.ok(cue.length>0,'sound started for '+gift.id);
  signatures.add(JSON.stringify(cue));
 }
 assert.equal(signatures.size,catalog.gifts.length,'21 distinct sound patterns');
 const before=events.length;
 engine.setSound(false);const h=element('section');h.isConnected=true;const clean=engine.play(h,{code:'gift_lion',name:'أسد'});
 assert.equal(events.length,before,'muted confirmed event does not autoplay');clean();
 engine.previewSound('gift_lion');assert.ok(events.length>before,'explicit preview permitted once');
 assert.equal(engine.soundEnabled(),false,'preview does not enable automatic future effects');
 engine.setSound(true);engine.previewSound('gift_eagle');assert.ok(engine.soundEnabled());
});

test('animated gift overlay is private to a confirmed event and has cleanup',()=>{
 const {engine,element,events,callbacks}=harness();
 const host=element('section');host.isConnected=true;
 const clean=engine.play(host,{code:'gift_eagle',sender:'مرسل',recipient:'صاحب البث',name:'نسر',combo_count:2});
 assert.ok(host.children.length>0);
 assert.ok(host.children[0].children.some(c=>c.className==='gift-3d-canvas'));
 callbacks.shift()(300);
 assert.ok(events.length>0);
 clean();clean();
 assert.equal(host.children[0].isConnected,false);
 assert.equal(engine.soundEnabled(),true);
 engine.stop();
});

test('live gift UI has inline two-step confirmation, no recipient fallback and measured controls',()=>{
 assert.match(stage,/readyFingerprint!==fingerprint/);
 const recipientCode=stage.slice(stage.indexOf('function recipientOf(snapshot)'),stage.indexOf('function updateRecipients(snapshot)'));
 const host={user_id:1,owner:true},viewer={user_id:2},self={user_id:3};
 const snapshot={speakers:[host],participants_visible:[viewer,self]};
 function recipient(seat,person,state=snapshot){
   return vm.runInNewContext(recipientCode+';recipientOf(snapshot)',{selectedSeatId:seat,selectedPerson:person,config:{userId:3},snapshot:state});
 }
 assert.equal(recipient(null,null),host);
 assert.equal(recipient(2,viewer),viewer);
 assert.equal(recipient(3,self),null);
 assert.equal(recipient(9,null),null);
 assert.equal(recipient(9,{user_id:9}),null);
 assert.doesNotMatch(stage,/confirm\('تأكيد إرسال/);
 assert.match(stage,/RelaxiaGiftCinema\.play\(box,g\)/);
 assert.match(stage,/icon\.src=selected\.icon_url/);
 assert.match(stage,/previewArt\.replaceChildren\(document\.createTextNode\('الصورة غير متاحة'\)\)/);
 assert.doesNotMatch(stage,/previewArt\.replaceChildren\(document\.createTextNode\(selected\.symbol\)\)/);
 assert.match(stage,/icon\.src=reviewPoster\|\|g\.icon_url/);
 assert.match(stage,/function syncRoomFooterMetrics/);
 assert.match(page,/gift-cinema\.js\?v=cinema-open-review-2/);
 assert.match(page,/gift-cinema\.css\?v=royal-visual-open-review-2/);
 assert.match(page,/relaxia-voice-royal\.css\?v=presence-1/);
 assert.doesNotMatch(page,/syriatelCashLink/);
 assert.doesNotMatch(page,/0997991404/);
 const stageIndex=page.indexOf('live-stage.js?v=');
 assert.ok(stageIndex>page.indexOf('gift-cinema.js?v=cinema-open-review-2'));
});


const EXPECTED=['gift_clap','gift_coffee','gift_heart','gift_teddy','gift_butterfly','gift_cake','gift_star'];
const manifest=JSON.parse(fs.readFileSync(path.join(root,'gifts/open-review/MANIFEST.json'),'utf8'));
test('exact catalog and seven licensed triplets, no optional or premium mapping, gate off by default',()=>{
 const off=harness({optIn:false});assert.equal(off.engine.soundEnabled(),false);assert.equal(off.engine.posterUrl('gift_clap'),null);assert.equal(off.engine.durationMs('gift_clap'),0);assert.deepEqual(Array.from(off.engine.reviewCodes()),[]);
 const on=harness({review:true});assert.deepEqual(Array.from(on.engine.reviewCodes()).sort(),EXPECTED.slice().sort());assert.deepEqual(manifest.assets.map(a=>a.code).sort(),EXPECTED.slice().sort());
 let total=0;for(const a of manifest.assets){assert.ok(catalog.gifts.some(g=>g.id===a.code));assert.ok(on.engine.posterUrl(a.code).endsWith(a.code+'/poster.webp'));assert.equal(on.engine.durationMs(a.code),a.review_duration_ms+500);for(const [f,meta] of Object.entries(a.files)){const bytes=fs.readFileSync(path.join(root,'gifts/open-review',a.code,f));total+=bytes.length;assert.equal(bytes.length,meta.bytes);assert.equal(crypto.createHash('sha256').update(bytes).digest('hex'),meta.sha256)}}
 assert.ok(total<4*1024*1024);for(const c of ['gift_lion','gift_blue_whale','gift_supercar','gift_rocket','unknown'])assert.equal(on.engine.posterUrl(c),null);assert.doesNotMatch(page,/RELAXIA_OPEN_GIFT_REVIEW\s*=/);
});
function visual(host){return host.children.find(x=>x.className.startsWith('gift-open-art'))}
test('review actual animated WebP element, static poster on load failure and reduced motion',()=>{
 const {engine,element}=harness({review:true,optIn:false});const h=element('section');h.isConnected=true;const dispose=engine.preview(h,{code:'gift_butterfly'});const wrap=visual(h);assert.ok(wrap);
 const poster=wrap.children.find(x=>x.className==='gift-open-poster');const anim=wrap.children.find(x=>x.className==='gift-open-animation');assert.ok(poster.src.endsWith('/gift_butterfly/poster.webp'));assert.ok(anim.src.includes('/gift_butterfly/animation.webp#gift-view-'));assert.equal(anim.hidden,true);assert.equal(poster.hidden,false);
 anim.dispatch('load');assert.equal(anim.hidden,false);assert.equal(poster.hidden,true);anim.dispatch('error');assert.equal(anim.isConnected,false);assert.equal(poster.hidden,false);dispose();assert.equal(wrap.isConnected,false);
 const reduced=harness({review:true,reduced:true,optIn:false}),h2=reduced.element('section');h2.isConnected=true;const clean=reduced.engine.preview(h2,{code:'gift_butterfly'});assert.equal(visual(h2).children.filter(x=>x.className==='gift-open-animation').length,0);clean();
});
test('review audio exact existing source, persistent opt-in, preview once, no overlap and cleanup',async()=>{
 const {engine,element,mediaEvents,fakeWindow}=harness({review:true,optIn:false});const h=element('section');h.isConnected=true;
 let clean=engine.play(h,{code:'gift_clap',name:'تصفيق'});assert.equal(mediaEvents.filter(x=>x[0]==='play').length,0);clean();engine.previewSound('gift_clap');assert.equal(engine.soundEnabled(),false);assert.deepEqual(mediaEvents.at(-1),['play','/static/core/gifts/open-review/gift_clap/sound.ogg',.20]);
 engine.setSound(true);clean=engine.play(h,{code:'gift_heart',name:'قلب'});assert.ok(mediaEvents.some(x=>x[0]==='pause'&&x[1].includes('gift_clap')));assert.deepEqual(mediaEvents.at(-1),['play','/static/core/gifts/open-review/gift_heart/sound.ogg',.20]);
 const count=mediaEvents.length;engine.previewSound('gift_star');assert.equal(mediaEvents.length,count);engine.setSound(false);assert.ok(mediaEvents.at(-1)[0]==='pause');clean();engine.setSound(true);engine.previewSound('gift_cake');fakeWindow.document.visibilityState='hidden';fakeWindow.document.events.visibilitychange();assert.ok(mediaEvents.at(-1)[0]==='pause');
 const rejected=harness({review:true,optIn:true,audioReject:true});rejected.engine.previewSound('gift_butterfly');await Promise.resolve();await Promise.resolve();assert.ok(rejected.mediaEvents.some(x=>x[0]==='pause'));assert.equal(rejected.events.length,0);
});
test('rejected hero review neutral, no legacy triangle thumbnail or sound',()=>{
 const x=harness({review:true,optIn:true});const h=x.element('section');h.isConnected=true;
 for(const code of ['gift_lion','gift_blue_whale','gift_supercar']){const close=x.engine.preview(h,{code});assert.ok(h.children.some(c=>c.className==='gift-open-neutral preview'));close();const canvas=x.element('canvas');canvas.isConnected=true;const before=x.canvasEvents.filter(a=>a==='fill').length;x.engine.thumbnail(canvas,code);assert.equal(x.canvasEvents.filter(a=>a==='fill').length,before);x.engine.previewSound(code);assert.equal(x.events.length,0);assert.equal(x.mediaEvents.length,0)}
});
