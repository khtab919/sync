/* Local, explicitly selected, authorized audio only. Never upload files or
 * capture device/system playback. Publish a distinct LiveKit source, not mic. */
(function(global){
'use strict';
function create({allowed,participant,source}){
 let active=null,selected=null,generation=0,volume=.5,root=null,rights=false,error='',busy=false;
 const supported=()=>!!(global.AudioContext&&source&&global.URL?.createObjectURL);
 const can=()=>supported()&&allowed();
 function node(tag,text){const n=document.createElement(tag);if(text)n.textContent=text;return n}
 function render(){
  if(!root?.isConnected)return;
  root.replaceChildren();
  const p=node('p','اختر ملفًا صوتيًا تملك حق بثه. لا يُرفع الملف إلى الخادم؛ يسمعه المشاركون أثناء التشغيل.');
  root.append(p);
  const label=node('label','أؤكد أن لدي حق بث الملف المختار');
  const agreement=node('input');agreement.type='checkbox';agreement.checked=rights;
  agreement.onchange=()=>{rights=agreement.checked;if(!rights)stop();render();};
  label.prepend(agreement);root.append(label);
  const file=node('input');file.type='file';file.accept='audio/*';file.setAttribute('aria-label','اختيار ملف صوتي');file.disabled=!rights||busy||!!active||!can();
  file.onchange=()=>{const f=file.files?.[0];if(!f)return;
   if(!rights||!f.type.startsWith('audio/')||!f.size||f.size>24*1024*1024){selected=null;error='اختر ملفًا صوتيًا صالحًا بحجم لا يتجاوز 24 ميغابايت';}
   else{selected=f;error='';}render();};
  root.append(file,node('p',active?(active.audio.paused?'متوقف مؤقتًا':'يُبث الصوت الآن'):selected?'الملف جاهز. اضغط تشغيل للبث.':'لم يتم اختيار ملف'));
  const row=node('div');
  function action(text,fn,disabled){const b=node('button',text);b.type='button';b.disabled=disabled;b.onclick=fn;row.append(b);}
  action(active?.audio.paused?'استئناف':'تشغيل',()=>start(),busy||!rights||!can()||!selected||!!(active&&!active.audio.paused));
  action('إيقاف مؤقت',()=>{active?.audio.pause();render()},!active||active.audio.paused||busy);
  action('إيقاف',()=>stop(),!selected&&!active&&!busy);
  root.append(row);
  const gainLabel=node('label','مستوى الموسيقى');const slider=node('input');slider.type='range';slider.min='0';slider.max='100';slider.value=String(Math.round(volume*100));slider.setAttribute('aria-label','مستوى الموسيقى');
  slider.oninput=()=>{volume=Number(slider.value)/100;if(active)active.gain.gain.value=volume};gainLabel.append(slider);root.append(gainLabel);
  if(error){const e=node('p',error);e.setAttribute('role','status');root.append(e)}
 }
 function clean(a){
  if(!a)return;
  a.audio.pause();a.audio.removeEventListener('ended',a.ended);a.audio.removeEventListener('error',a.failed);
  a.audio.removeAttribute('src');a.audio.load();
  if(a.track){a.track.stop();Promise.resolve(a.peer.unpublishTrack(a.track,true)).catch(()=>{});}
  a.stream?.getTracks().forEach(t=>t.stop());
  a.ctx?.close().catch(()=>{});if(a.url)URL.revokeObjectURL(a.url);
 }
 function stop(){generation++;busy=false;const a=active;active=null;selected=null;error='';clean(a);render()}
 async function start(){
  if(!rights||!can()||!selected||busy)return;
  if(active){try{await active.ctx.resume();await active.audio.play();render()}catch(_){stop();error='تعذّر استئناف الملف';render()}return}
  busy=true;const id=++generation,peer=participant();let a;
  try{
   if(!peer)throw Error('unavailable');
   const ctx=new AudioContext(),audio=document.createElement('audio'),url=URL.createObjectURL(selected);
   a={ctx,audio,url,peer,track:null,stream:null,gain:null};active=a;
   audio.preload='metadata';audio.src=url;
   const input=ctx.createMediaElementSource(audio),gain=ctx.createGain(),out=ctx.createMediaStreamDestination();
   a.gain=gain;a.stream=out.stream;a.track=out.stream.getAudioTracks()[0];gain.gain.value=volume;input.connect(gain);gain.connect(out);
   a.ended=()=>stop();a.failed=()=>{stop();error='صيغة الملف غير مدعومة أو تعذّرت قراءته';render()};audio.addEventListener('ended',a.ended);audio.addEventListener('error',a.failed);
   await ctx.resume();
   if(id!==generation||!can())throw Error('revoked');
   const publishing=peer.publishTrack(a.track,{source,name:'relaxia-local-room-audio'});
   publishing.then(()=>{if(id!==generation||active!==a)Promise.resolve(peer.unpublishTrack(a.track,true)).catch(()=>{})},()=>{});
   let timer;try{await Promise.race([publishing,new Promise((_,reject)=>{timer=setTimeout(()=>reject(Error('timeout')),8000)})])}
   finally{clearTimeout(timer)}
   if(id!==generation||!can())throw Error('revoked');
   await audio.play();
   if(id!==generation||!can())throw Error('revoked');
   error='';
  }catch(_){if(a)clean(a);if(id===generation){active=null;selected=null;error='تعذّر تشغيل الموسيقى. تحقق من الاتصال وصيغة الملف.'}}
  finally{if(id===generation){busy=false;render()}}
 }
 function mount(box){root=box;render()}
 function suspend(){if(active||busy)stop()}
 function invalid(){error="الملف غير صالح أو لا يمكن قراءته. اختر ملفًا صوتيًا لا يتجاوز 24 ميغابايت.";render()}
 return {allowed:can,mount,stop,suspend,invalid,refresh:()=>{if(selected||active)render()}};
}
global.RelaxiaRoomAudio={create};
})(globalThis);
