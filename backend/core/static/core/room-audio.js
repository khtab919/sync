/* Local, explicitly selected, authorized audio only. Never upload files or
 * capture device/system playback. Publish a distinct LiveKit source, not mic. */
(function(global){
'use strict';
function create({allowed,participant,source}){
 let active=null,selected=null,generation=0,volume=.5,monitorVolume=.35,monitorEnabled=true,root=null,rights=false,error='',busy=false,directLibrary=false;
 const supported=()=>!!(global.AudioContext&&source&&global.URL?.createObjectURL);
 const can=()=>supported()&&allowed();
 function node(tag,text){const n=document.createElement(tag);if(text)n.textContent=text;return n}
 function render(){
  if(!root?.isConnected)return;
  root.replaceChildren();
  const p=node('p','اختر مقطعًا تملك حق بثه من مكتبة هاتفك. عند الضغط على تشغيل يسمعه المشاركون وأنت. لا يُرفع الملف إلى الخادم.');p.className='music-description';
  root.append(p);
  // New native library browsers acknowledge rights once *after* selection.
  // Legacy APKs retain the pre-picker checkbox and their existing native flow.
  if(!directLibrary||selected){
   const label=node('label','أؤكد أن لدي حق بث الملف المختار');label.className='music-rights';
   const agreement=node('input');agreement.type='checkbox';agreement.checked=rights;
   agreement.onchange=()=>{rights=agreement.checked;if(!rights&&(active||busy))stop();render();};
   label.prepend(agreement);root.append(label);
  }
  const file=node('input');file.type='file';file.accept='audio/*';file.setAttribute('aria-label','اختيار ملف صوتي');file.disabled=(!directLibrary&&!rights)||busy||!!active||!can();
  file.className='music-file-input';file.tabIndex=-1;
  const pick=node('button',directLibrary?'فتح مكتبة الموسيقى':'فتح مكتبة الهاتف أو اختيار مقطع');pick.type='button';pick.className='music-pick';pick.disabled=file.disabled;pick.onclick=()=>{if(!file.disabled)file.click()};
  const fileName=node('span',selected?.name||'مكتبة الهاتف • MP3، WAV أو ملف صوتي مدعوم');fileName.className='music-filename';
  const pickCard=node('div');pickCard.className='music-pick-card';pickCard.append(pick,fileName,file);root.append(pickCard);
  const hint=node('p',directLibrary?'اختر مقطعًا من مكتبة هاتفك ثم أكّد حق بثه هنا. اختيار ملف واحد متاح فقط كبديل.':'في Android 11 فأحدث امنح تطبيق Relaxia إذن قراءة الموسيقى لفتح المكتبة؛ اختيار ملف واحد بديل عند عدم توفرها.');hint.className='music-description';root.append(hint);
  file.onchange=()=>{const f=file.files?.[0];if(!f)return;
   if(directLibrary)rights=false;
   if(!directLibrary&&!rights){selected=null;error='أكّد حقك في بث المقطع أولًا.';}
   else if(!f.type.startsWith('audio/')){selected=null;error='صيغة المقطع غير معرّفة كملف صوتي مدعوم.';}
   else if(!f.size){selected=null;error='تعذّرت قراءة المقطع من الهاتف. اختر مقطعًا محليًا آخر.';}
   else if(f.size>24*1024*1024){selected=null;error='حجم المقطع أكبر من 24 ميغابايت.';}
   else{selected=f;error='';}render();};
  const status=node('p',busy?'جارٍ تجهيز الصوت والاتصال…':active?(active.audio.paused?'متوقف مؤقتًا':monitorEnabled?'الموسيقى تعمل لديك وللمشاركين':'تُبث الموسيقى للمشاركين • المعاينة الشخصية مكتومة'):selected?(rights?'المقطع جاهز. اضغط تشغيل للبث.':'أكّد حق بث المقطع المختار قبل تشغيله.'):'لم يتم اختيار مقطع');status.className='music-status';status.setAttribute('role','status');root.append(status);
  const row=node('div');row.className='music-transport';
  function action(text,fn,disabled,kind){const b=node('button',text);b.type='button';b.className='music-action '+kind;b.disabled=disabled;b.onclick=fn;row.append(b);}
  action(active?.audio.paused?'استئناف':'تشغيل',()=>start(),busy||!rights||!can()||!selected||!!(active&&!active.audio.paused),'primary');
  action('إيقاف مؤقت',()=>{active?.audio.pause();render()},!active||active.audio.paused||busy,'pause');
  action('إيقاف',()=>stop(),!selected&&!active&&!busy,'danger');
  root.append(row);
  const gainLabel=node('label','مستوى الموسيقى');gainLabel.className='music-gain';const value=node('span',Math.round(volume*100)+'٪');value.className='music-gain-value';gainLabel.append(value);const slider=node('input');slider.type='range';slider.min='0';slider.max='100';slider.value=String(Math.round(volume*100));slider.setAttribute('aria-label','مستوى الموسيقى');
  slider.oninput=()=>{volume=Number(slider.value)/100;value.textContent=Math.round(volume*100)+'٪';if(active)active.gain.gain.value=volume};gainLabel.append(slider);root.append(gainLabel);
  if(active&&!busy){
   const monitorLabel=node('label','استمع على هاتفي');monitorLabel.className='music-rights';
   const monitor=node('input');monitor.type='checkbox';monitor.checked=monitorEnabled;
   monitor.onchange=()=>{monitorEnabled=monitor.checked;active.monitor.gain.value=monitorEnabled?monitorVolume:0;render()};
   monitorLabel.prepend(monitor);root.append(monitorLabel);
   const localLabel=node('label','مستوى الاستماع على هاتفي');localLabel.className='music-gain';
   const localValue=node('span',Math.round(monitorVolume*100)+'٪');localValue.className='music-gain-value';localLabel.append(localValue);
   const local=node('input');local.type='range';local.min='0';local.max='100';local.value=String(Math.round(monitorVolume*100));local.disabled=!monitorEnabled;local.setAttribute('aria-label','مستوى الاستماع على هاتفي');
   local.oninput=()=>{monitorVolume=Number(local.value)/100;localValue.textContent=Math.round(monitorVolume*100)+'٪';active.monitor.gain.value=monitorEnabled?monitorVolume:0};localLabel.append(local);root.append(localLabel);
   const headphones=node('p','يُفضّل استخدام سماعات لتجنّب رجوع الموسيقى إلى الميكروفون. مستوى الاستماع على هاتفك مستقل عن مستوى البث.');headphones.className='music-description';root.append(headphones);
  }
  if(error){const e=node('p',error);e.setAttribute('role','status');root.append(e)}
 }
 function clean(a){
  if(!a||a.cleaned)return;a.cleaned=true;a.cancelDecode?.();
  a.audio.pause();a.audio.removeEventListener('ended',a.ended);a.audio.removeEventListener('error',a.failed);
  a.audio.removeAttribute('src');a.audio.load();
  if(a.track){a.track.stop();if(a.published)Promise.resolve(a.peer.unpublishTrack(a.track,true)).catch(()=>{});}
  try{a.monitor?.disconnect()}catch(_){}
  a.stream?.getTracks().forEach(t=>t.stop());
  a.ctx?.close().catch(()=>{});if(a.url)URL.revokeObjectURL(a.url);
 }
 function stop(){generation++;busy=false;const a=active;active=null;selected=null;error='';if(directLibrary)rights=false;monitorEnabled=true;monitorVolume=.35;clean(a);render()}
 function bounded(task,ms,code){let timer;return Promise.race([task,new Promise((_,reject)=>{timer=setTimeout(()=>reject(Error(code)),ms)})]).finally(()=>clearTimeout(timer))}
 function decodeReady(a){
  if(a.audio.readyState>=2)return Promise.resolve();
  return new Promise((resolve,reject)=>{
   let timer;const finish=err=>{clearTimeout(timer);a.audio.removeEventListener('canplay',ready);a.audio.removeEventListener('error',failed);a.cancelDecode=null;err?reject(Error(err)):resolve()};
   const ready=()=>finish(),failed=()=>finish('decode');
   a.cancelDecode=()=>finish('cancelled');
   a.audio.addEventListener('canplay',ready,{once:true});a.audio.addEventListener('error',failed,{once:true});
   timer=setTimeout(()=>finish('decode_timeout'),10000);
   a.audio.load();
  });
 }
 async function start(){
  if(!rights||!can()||!selected||busy)return;
  if(active){const a=active;try{await bounded(a.ctx.resume(),6000,'context');await bounded(a.audio.play(),8000,'play');render()}catch(_){if(active===a){stop();error='تعذّر استئناف الصوت. تحقق من محرك الوسائط على الهاتف.';render()}}return}
  busy=true;const id=++generation,peer=participant();let a,phase='context';render();
  try{
   if(!peer)throw Error('unavailable');
   const ctx=new AudioContext(),audio=document.createElement('audio'),url=URL.createObjectURL(selected);
   a={ctx,audio,url,peer,track:null,stream:null,gain:null};active=a;
   audio.preload='auto';audio.src=url; // set only after explicit Play, so decode readiness can be verified
   const input=ctx.createMediaElementSource(audio),gain=ctx.createGain(),monitor=ctx.createGain(),out=ctx.createMediaStreamDestination();
   a.gain=gain;a.monitor=monitor;a.stream=out.stream;a.track=out.stream.getAudioTracks()[0];
   gain.gain.value=volume;monitor.gain.value=monitorEnabled?monitorVolume:0;
   input.connect(gain);gain.connect(out);input.connect(monitor);monitor.connect(ctx.destination);
   a.ended=()=>stop();a.failed=()=>{if(id===generation){stop();error='تعذّرت قراءة المقطع أثناء التشغيل.';render()}};
   audio.addEventListener('ended',a.ended);
   await bounded(ctx.resume(),6000,'context');
   if(ctx.state!=='running')throw Error('context');
   if(id!==generation||!can())throw Error('revoked');
   phase='decode';await decodeReady(a);
   if(id!==generation||!can())throw Error('revoked');
   phase='publish';const publishing=peer.publishTrack(a.track,{source,name:'relaxia-local-room-audio'});
   publishing.then(()=>{if(id!==generation||active!==a||a.cleaned)Promise.resolve(peer.unpublishTrack(a.track,true)).catch(()=>{});else a.published=true},()=>{});
   await bounded(publishing,8000,'publish_timeout');
   if(id!==generation||!can())throw Error('revoked');
   phase='play';await bounded(audio.play(),8000,'play_timeout');
   audio.addEventListener('error',a.failed);
   if(id!==generation||!can())throw Error('revoked');
   error='';
  }catch(e){if(a)clean(a);if(id===generation){active=null;
   if(e?.message==='revoked'){selected=null;error='تغيّرت صلاحية بث الموسيقى في الغرفة.'}
   else if(phase==='decode'){selected=null;error='تعذّر قراءة المقطع أو فك صيغته. اختر ملف MP3 أو WAV محليًا وسليمًا.'}
   else if(phase==='publish'){error='تعذّر إرسال مسار الموسيقى للمشاركين. تحقق من الاتصال ثم اضغط تشغيل مجددًا.'}
   else if(phase==='play'){error='تعذّر بدء تشغيل المقطع بعد تجهيزه. تحقق من صوت الهاتف ومحرك الوسائط ثم أعد المحاولة.'}
   else{error='تعذّر تشغيل محرك الصوت على الهاتف. حدّث Android System WebView ثم أعد المحاولة.'}
  }}
  finally{if(id===generation){busy=false;render()}}
 }
 function mount(box,openPicker=false){
  directLibrary=global.LayaliLive?.canBrowseRoomAudio?.()===true;
  // Versioned negotiation is consumed by the trusted Android room chooser.
  // Older APKs lack this bridge method and retain the prior rights flow.
  global.relaxiaRoomAudioDirectLibraryV1=directLibrary;
  root=node('div');root.className='room-music-content';box.replaceChildren(root);render();
  // Synchronous user-gesture path only; no automatic permission or playback.
  // On reopening an existing selection keep the controls rather than reopening.
  if(openPicker===true&&directLibrary&&!selected&&!active){const input=root.querySelector('input[type=file]');if(input&&!input.disabled)input.click()}
 }
 function suspend(){if(active||busy)stop()}
 function invalid(){error="الملف غير صالح أو لا يمكن قراءته. اختر ملفًا صوتيًا لا يتجاوز 24 ميغابايت.";render()}
 return {allowed:can,mount,stop,suspend,invalid,refresh:()=>{if(selected||active)render()}};
}
global.RelaxiaRoomAudio={create};
})(globalThis);
