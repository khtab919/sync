'use strict';
if(typeof LivekitClient==='undefined'||typeof RelaxiaMedia==='undefined')throw Error('live_dependencies_unavailable');
const config=JSON.parse(document.getElementById('config').textContent),$=id=>document.getElementById(id);
const {Room,RoomEvent,Track,ConnectionState}=LivekitClient;
let room,closed=false,muted=false,speakerMuted=false,cameraOff=false,facing='user',commentsVisible=true,lastComments='',leaving=false,retrying=false,polling=false;
let mediaRetryExhausted=false,telemetryReceivedAt=0,audiencePortraitKey='';
let activeSpeakerIds=new Set(),audioSeatSignature='',reconnectSince=0,controlFailures=0,connecting=false;
let stableViewportHeight=Math.max(window.innerHeight||0,document.documentElement.clientHeight||0);
function updateRoomViewport(){
 // Android IME and browser chrome both resize visualViewport. Keyboard focus
 // alone is NOT proof that the keyboard is showing: do not obscure seats.
 const visual=window.visualViewport;
 const layoutHeight=document.documentElement.clientHeight||window.innerHeight;
 const visible=visual?Math.min(layoutHeight,visual.height):layoutHeight;
 const height=Math.max(1,Math.round(visible));
 const focus=document.activeElement?.id==='text';
 if(!focus)stableViewportHeight=Math.max(stableViewportHeight,height);
 const keyboardVisible=focus&&(stableViewportHeight-height>=145);
 document.body.classList.toggle('ime-open',keyboardVisible);
 document.body.classList.remove('chat-focused');
 document.documentElement.style.setProperty('--room-viewport-height',height+'px');
}
updateRoomViewport();
window.visualViewport?.addEventListener('resize',updateRoomViewport,{passive:true});
window.addEventListener('resize',updateRoomViewport,{passive:true});
/* Footer height is device-dependent (font scale, keyboard, cutout, safe areas).
   Use its measured height to keep comments and seats above the working controls. */
function syncRoomFooterMetrics(){
 const footer=document.querySelector('#stage footer'),stage=$('stage');
 if(!footer||!stage)return;
 const height=Math.ceil(footer.getBoundingClientRect().height);
 if(height>0)stage.style.setProperty('--room-footer-height',Math.max(124,height+6)+'px');
}
const roomFooter=document.querySelector('#stage footer');
const footerSizeObserver=roomFooter&&typeof ResizeObserver!=='undefined'?new ResizeObserver(syncRoomFooterMetrics):null;
if(roomFooter&&footerSizeObserver)footerSizeObserver.observe(roomFooter);
window.visualViewport?.addEventListener('resize',syncRoomFooterMetrics,{passive:true});
window.addEventListener('resize',syncRoomFooterMetrics,{passive:true});
requestAnimationFrame(syncRoomFooterMetrics);
let roomMusicMuted=false,roomMusicBackground=false;
let state={},speaking=false,activating=false,latestGift=0,haveGiftBaseline=false,giftQueue=[],effectBusy=false,giftKey=null,giftPending=null,quality=720,serverOffset=0;
// Keep the current gift recipient list in sync with server-approved speakers.
let activeGiftRecipientSync=null;
const roomMusic=window.RelaxiaRoomAudio?.create({
 allowed:()=>config.roomAudioEnabled===true&&config.owner===true&&config.mode==='audio'&&
  window.LayaliLive?.canPickRoomAudio?.()===true&&!closed&&!leaving&&!roomMusicBackground&&
  room?.state===ConnectionState.Connected&&state.can_publish===true&&
  (state.publish_sources||[]).includes('screen_share_audio'),
 participant:()=>room?.localParticipant,
 source:Track.Source.ScreenShareAudio
});
window.relaxiaStopRoomAudio=()=>roomMusic?.suspend();
window.relaxiaRoomAudioInvalid=()=>roomMusic?.invalid();
function updateRoomMusic(){const b=$('roomMusic'),ready=!!roomMusic?.allowed();if(b)b.hidden=!ready;$('stage').classList.toggle('has-room-music',ready);if(!ready){if(roomMusicBackground)roomMusic?.suspend();else roomMusic?.stop()}}
function roomMusicSheet(){if(!roomMusic?.allowed())return;roomMusic.mount(sheet('إضافة موسيقى'));}

let preparedTracks=[],mediaFault=false,mediaReady=false;
const path='/api/live/'+config.id+'/control';
document.body.classList.toggle('audio-mode',config.mode==='audio');
$('name').textContent=config.ownerName;$('title').textContent='ID: '+(config.ownerPublicId||'—');document.title='Relaxia · '+config.title;
$('profile').onclick=()=>{if(!config.owner&&window.LayaliLive?.canOpenProfile()){window.LayaliLive.openProfile(config.ownerId);return;}const box=sheet('ملف صاحب الغرفة');note(box,config.ownerName);note(box,'ID: '+(config.ownerPublicId||'—'));note(box,config.title)};
async function api(action){const abort=new AbortController(),timer=setTimeout(()=>abort.abort(),8000);try{const r=await fetch(path,{method:action?'POST':'GET',headers:{'Content-Type':'application/json','X-Live-Control':config.control},body:action?JSON.stringify(action):undefined,signal:abort.signal,cache:'no-store'});const value=await r.json();if(!r.ok)throw Error(value.error||'network');return value}finally{clearTimeout(timer)}}
function diagnostic(stage,outcome,reason=''){api({action:'media_diagnostic',stage,outcome,reason,build:'media-1'}).catch(()=>{})}
function mediaMessage(e){
 mediaFault=true;mediaReady=false;$('connection').classList.add('media-fault');const labels={camera_capture:'تعذر تشغيل الكاميرا',camera_preview:'الكاميرا لا تعرض صورة',microphone_capture:'تعذر تشغيل الميكروفون',media_publish:'تعذر نشر الصوت أو الصورة',room_video:'نُشر الفيديو لكن لم تظهر صورته داخل الغرفة'};
 const reasons={NotAllowedError:'تحقق من أذونات التطبيق والكاميرا في Android.',NotReadableError:'قد تكون الكاميرا أو الميكروفون مستخدمة في تطبيق آخر.',NotFoundError:'لم يعثر الجهاز على الكاميرا أو الميكروفون.'};
 $('status').textContent=(labels[e.stage]||'تعذر تجهيز البث')+' · '+(reasons[e.reason]||'أعد المحاولة أو ارجع وافتح البث مجددًا.');$('retryMedia').hidden=false;diagnostic(e.stage,'failed',e.reason);
}
function message(e){if(e.name==='MediaFailure'){mediaMessage(e);return}$('connection').classList.remove('is-ready');$('status').textContent=({'insufficient_balance':'رصيدك لا يكفي. اشحن من المحفظة قبل إرسال الهدية.','broadcast_ended':'انتهى البث','stage_full':'اكتملت مقاعد الضيوف','pending_gift_retry':'أعد محاولة الهدية السابقة أولًا لتجنب خصم غير واضح.','invalid_gift_combo':'عدد الهدايا أو الإجمالي غير مسموح.','payment_request_conflict':'طلب الهدية تغيّر. تحقق من العملية السابقة قبل إعادة الإرسال.','media_permission_required':'لم تمنح إذن الميكروفون أو الكاميرا. يمكنك الاستمرار بالمشاهدة.','stage_unavailable':'طلبات الانضمام غير متاحة في هذا البث','price_confirmation_required':'تغير السعر؛ افتح الهدايا مجددًا','invalid_pk_teams':'اختر متحدثين متصلين في فريقين مختلفين','slow_down':'انتظر قليلًا قبل إعادة الطلب','pk_already_active':'هناك منافسة جارية بالفعل'})[e.message]||'تعذّر تنفيذ الطلب. تحقق من الاتصال.'}
function releasePrepared(){for(const track of preparedTracks){track.detach().forEach(el=>el.closest('.tile')?.remove());track.stop()}preparedTracks=[]}
function stop(label){roomMusic?.stop();window.RelaxiaGiftCinema?.stop();releasePrepared();if(closed)return;closed=true;room?.removeAllListeners();room?.disconnect();document.querySelectorAll('audio[data-live-remote]').forEach(el=>el.remove());$('ended').hidden=false;$('endedTitle').textContent=label;document.querySelectorAll('footer button,footer input').forEach(el=>el.disabled=true);$('video').replaceChildren();if($('sheet').open)$('sheet').close();if($('liveEndDialog').open)$('liveEndDialog').close()}
function leave(){roomMusic?.stop();window.RelaxiaGiftCinema?.stop();releasePrepared();document.querySelectorAll('audio[data-live-remote]').forEach(el=>el.remove());if(window.LayaliLive){leaving=true;closed=true;room?.disconnect();window.LayaliLive.closeRoom()}else stop('غادرت البث')}
$('closeEnded').onclick=()=>window.LayaliLive?window.LayaliLive.closeRoom():history.back();
// Fixed vector paths keep microphone/speaker states legible on Android WebView.
function setMediaControlIcon(button,kind,off){
 const paths=kind==='mic'
  ? '<rect x="9" y="2" width="6" height="12" rx="3"/><path d="M5 10v2a7 7 0 0 0 14 0v-2M12 19v3M8 22h8"/>'
  : '<path d="M11 5 6 9H3v6h3l5 4zM15 8a6 6 0 0 1 0 8M18 5a10 10 0 0 1 0 14"/>';
 button.innerHTML='<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">'+paths+(off?'<path d="m3 3 18 18"/>':'')+'</svg>';
}
function updateSpeakerControl(){
 const button=$('speaker');if(!button)return;
 setMediaControlIcon(button,'speaker',speakerMuted);
 button.setAttribute('aria-label',speakerMuted?'تشغيل صوت الغرفة':'كتم صوت الغرفة');
 button.setAttribute('aria-pressed',String(speakerMuted));
 button.title=speakerMuted?'تشغيل صوت الغرفة':'كتم صوت الغرفة';
}
const remoteAudioElements=new WeakMap();
function hasRemoteRoomMusic(){return [...(room?.remoteParticipants?.values()||[])].some(peer=>peer.getTrackPublication(Track.Source.ScreenShareAudio)!=null)}
function classifyRemoteAudio(el,track,publication){
 if((publication?.source??track.source)===Track.Source.ScreenShareAudio)el.dataset.roomMusic='1';else delete el.dataset.roomMusic;
 el.muted=speakerMuted||(roomMusicMuted&&el.dataset.roomMusic==='1');
}
function renderTrack(track,participant,local=false,publication=null){
 if(!local&&track.kind===Track.Kind.Audio){const existing=remoteAudioElements.get(track);if(existing?.isConnected){classifyRemoteAudio(existing,track,publication);return existing}}
 const el=track.attach();el.controls=false;el.autoplay=true;el.playsInline=true;el.setAttribute('playsinline','');el.setAttribute('webkit-playsinline','');el.addEventListener('contextmenu',e=>e.preventDefault());
 if(track.kind===Track.Kind.Audio){
  if(local){track.detach(el);return}
  el.dataset.liveRemote='1';classifyRemoteAudio(el,track,publication);document.body.appendChild(el);remoteAudioElements.set(track,el);
  el.play().catch(()=>{
    if(!closed&&!speakerMuted&&!(roomMusicMuted&&el.dataset.roomMusic==='1')){
      speakerMuted=true;el.muted=true;updateSpeakerControl();
      $('status').textContent='الصوت يحتاج إذنك. اضغط زر 🔇 لتشغيل صوت الغرفة.';
      el.play().catch(()=>{});
    }
  });
  return el;
 }
 if(track.kind!==Track.Kind.Video)return;
 const key=participant.identity;document.querySelectorAll('.tile').forEach(t=>{if(t.dataset.identity===key)t.remove()});
 const tile=document.createElement('div');tile.className='tile';tile.dataset.identity=key;el.muted=local;if(local)el.setAttribute('muted','');
 if(local&&facing==='user')el.style.transform='scaleX(-1)';const label=document.createElement('small');label.textContent=state.speakers?.find(s=>s.identity===key)?.name||(local?config.userName:participant.identity==='host-'+config.ownerId?config.ownerName:'ضيف');tile.append(el,label);$('video').appendChild(tile);layout();el.play().catch(()=>{});return el;
}
function layout(){const n=document.querySelectorAll('.tile').length;$('video').classList.toggle('group',n>1);$('video').classList.toggle('many',n>4);$('video').hidden=config.mode==='audio';$('audioStage').hidden=config.mode!=='audio';}
async function configurePublishing(){
 const allowed=!!(config.owner||state.can_publish),sources=state.publish_sources||(config.mode==='audio'?['microphone']:['microphone','camera']);
 $('publisherControls').hidden=!speaking;$('camera').hidden=!sources.includes('camera');$('switch').hidden=!sources.includes('camera');
 if(!allowed&&speaking){await room.localParticipant.setMicrophoneEnabled(false);await room.localParticipant.setCameraEnabled(false);speaking=false;$('publisherControls').hidden=true;updateQuickMic()}
}
async function prepareTracks(){
 releasePrepared();mediaFault=false;mediaReady=false;$('connection').classList.remove('media-fault');$('retryMedia').hidden=true;$('status').textContent='جارٍ تجهيز الكاميرا والميكروفون…';
 const sources=state.publish_sources||(config.mode==='audio'?['microphone']:['microphone','camera']);
 preparedTracks=await RelaxiaMedia.prepare({sdk:LivekitClient,video:sources.includes('camera')&&!cameraOff,facing,isClosed:()=>closed||leaving,render:track=>renderTrack(track,{identity:'local-preview'},true),report:(stage,outcome)=>diagnostic(stage,outcome)});
}
async function enableTracks(){
 try{
  let roomVideo=null;
  for(const track of preparedTracks){
   const publication=await room.localParticipant.publishTrack(track,{source:track.kind===Track.Kind.Video?Track.Source.Camera:Track.Source.Microphone});
   if(!publication||!publication.track)throw Error('publication_missing');
   if(track.kind===Track.Kind.Video){
    track.detach().forEach(el=>el.closest('.tile')?.remove());
    roomVideo=renderTrack(track,room.localParticipant,true);
   }
   if(track.kind===Track.Kind.Audio&&muted)await track.mute();
  }
  // Verify the actual room renderer, not only the initial camera preview.
  if(roomVideo){
   $('status').textContent='جارٍ التحقق من صورة البث…';
   try{await RelaxiaMedia.frameReady(roomVideo,10000)}
   catch(e){throw new RelaxiaMedia.MediaFailure('room_video',e)}
  }
  mediaReady=true;speaking=true;diagnostic('media_publish','ready');await configurePublishing();updateQuickMic();
 }catch(e){room?.removeAllListeners();await room?.disconnect();releasePrepared();throw e.name==='MediaFailure'?e:new RelaxiaMedia.MediaFailure('media_publish',e)}
}
// Time out a stalled LiveKit handshake rather than locking the room forever.
async function connectWithTimeout(client,url,token){
 let timer;
 try{return await Promise.race([client.connect(url,token),new Promise((_,reject)=>{timer=setTimeout(()=>reject(Error('signaling_timeout')),18000)})])}
 finally{clearTimeout(timer)}
}
async function connect(token){
 if(connecting)throw Error('connection_already_pending');
 connecting=true;
 try{
 if(config.owner||speaking){await prepareTracks();if(!token){const fresh=await api({action:'token'});state.can_publish=fresh.can_publish;state.publish_sources=fresh.publish_sources;if(!fresh.can_publish){releasePrepared();throw Error('stage_unavailable')}token=fresh.token;}else if(state.can_publish===false){releasePrepared();throw Error('stage_unavailable')}}
 token=token||config.token;
 if(closed||leaving){releasePrepared();return}
 room=new Room({adaptiveStream:true,dynacast:true,audioCaptureDefaults:{echoCancellation:true,noiseSuppression:true,autoGainControl:true},videoCaptureDefaults:{resolution:{width:1280,height:720,frameRate:30},facingMode:facing},publishDefaults:{simulcast:false,videoEncoding:{maxBitrate:1500000,maxFramerate:30}}});
 let identityRefresh;
 const sessionRoom=room;
 room.on(RoomEvent.DataReceived,(_bytes,participant,_kind,topic)=>{
  if(topic!=='profile.changed'||participant||closed||leaving)return;
  clearTimeout(identityRefresh);
  identityRefresh=setTimeout(()=>refresh().catch(message),80);
 });
 room.on(RoomEvent.TrackSubscribed,(track,pub,participant)=>renderTrack(track,participant,false,pub));
 room.on(RoomEvent.TrackUnsubscribed,track=>{remoteAudioElements.delete(track);track.detach().forEach(el=>{const tile=el.closest('.tile');el.remove();tile?.remove()});layout()});
 room.on(RoomEvent.ConnectionStateChanged,s=>{if(s!==ConnectionState.Connected)roomMusic?.stop();updateRoomMusic();if(mediaFault)return;$('connection').classList.remove('is-ready');$('status').textContent=s===ConnectionState.Connected?((config.owner||speaking)&&!mediaReady?'جارٍ نشر الصوت والصورة…':'متصل'):s===ConnectionState.Reconnecting?'إعادة الاتصال…':'جارٍ الاتصال…'});
 room.on(RoomEvent.ConnectionQualityChanged,(q,p)=>{if(p===room.localParticipant&&['poor','lost'].includes(String(q).toLowerCase())){$('connection').classList.remove('is-ready');$('status').textContent='الشبكة ضعيفة · يجري تكييف الجودة'}});
 room.on(RoomEvent.ActiveSpeakersChanged,participants=>{activeSpeakerIds=new Set(participants.map(p=>p.identity));document.querySelectorAll('.audio-person').forEach(el=>el.classList.toggle('speaking',activeSpeakerIds.has(el.dataset.identity)))});
 room.on(RoomEvent.Disconnected,()=>{roomMusic?.stop();if(room===sessionRoom&&!closed&&!leaving)reconnect()});
 await connectWithTimeout(room,config.url,token);updateRoomMusic();mediaRetryExhausted=false;$('reconnectAction').hidden=true;for(const participant of room.remoteParticipants.values()){for(const publication of participant.trackPublications.values()){if(publication.isSubscribed&&publication.track)renderTrack(publication.track,participant,false,publication);}}if(closed||leaving){room.removeAllListeners();await room.disconnect();releasePrepared();return}if(config.owner||speaking)await enableTracks();$('status').textContent='مباشر';
 $('follow').hidden=config.mode!=='audio'&&config.owner;$('gift').hidden=true;$('speaker').hidden=config.mode!=='audio';updateSpeakerControl();updateQuickMic();
 layout();if(!polling){polling=true;poll()}
 }catch(e){room?.removeAllListeners();try{await room?.disconnect()}finally{releasePrepared();mediaReady=false}throw e}
 finally{connecting=false}
}
async function reconnect(){if(retrying||connecting||closed||leaving)return;roomMusic?.stop();retrying=true;mediaRetryExhausted=false;try{for(let attempt=0;attempt<6&&!closed&&!leaving;attempt++){$('connection').classList.remove('is-ready');$('status').textContent='إعادة الاتصال…';await new Promise(r=>setTimeout(r,Math.min(5000,1000*(attempt+1))));try{const fresh=await api({action:'token'});state.can_publish=fresh.can_publish;state.publish_sources=fresh.publish_sources;if(closed||leaving)return;room?.removeAllListeners();await room?.disconnect();document.querySelectorAll('audio').forEach(el=>el.remove());$('video').replaceChildren();if(state.can_publish===false&&!config.owner)speaking=false;await connect(fresh.token);return}catch(e){if(e.name==='MediaFailure'){mediaMessage(e);return}if(['broadcast_forbidden','broadcast_ended','live_authorization_required','admission_refunded','feature_restricted','broadcast_permission_required'].includes(e.message)){stop('انتهت صلاحية البث');return}}}if(!closed&&!leaving){mediaRetryExhausted=true;$('status').textContent='تعذّر اتصال الوسائط. أعد المحاولة.';$('reconnectAction').hidden=false}}finally{retrying=false}}
// Android System WebView can calculate a tiny CSS dialog max-height when
// visualViewport collapses or the stage was resized by Gboard. Position the
// modal in real, measured CSS pixels instead of relying on bottom/inset/100dvh.
function positionRoomSheet(){
 const modal=$('sheet');
 if(!modal?.open)return;
 const layoutHeight=Math.max(document.documentElement.clientHeight||0,window.innerHeight||0);
 const visual=window.visualViewport;
 const usableVisual=visual && visual.height>=240 && visual.height<=layoutHeight+2;
 const height=usableVisual?Math.min(layoutHeight,visual.height):layoutHeight;
 if(height<160)return;
 const offsetTop=usableVisual?Math.max(0,visual.offsetTop||0):0;
 const gallery=modal.classList.contains('gift-store-open');
 const inset=gallery?0:8;
 const ceiling=gallery?Math.min(680,Math.floor(height*(height<480?.72:.62))):Math.min(760,Math.floor(height*.78));
 const sheetHeight=gallery?ceiling:Math.min(ceiling,Math.max(130,$('sheetBody').scrollHeight+($('sheetTitle').parentElement.offsetHeight||48)+40));
 const top=Math.max(inset,Math.floor(offsetTop+height-sheetHeight-inset));
 if(gallery)modal.style.setProperty('--gift-sheet-height',sheetHeight+'px');
 const bounds={
  position:'fixed',top:top+'px',bottom:'auto',
  left:gallery?'0px':'10px',right:gallery?'0px':'10px',margin:'0 auto',
  width:gallery?'100%':'calc(100% - 20px)',height:sheetHeight+'px',
  maxHeight:sheetHeight+'px',minHeight:'0px',
  overflowY:'auto',overscrollBehavior:'contain'
 };
 for(const [key,value] of Object.entries(bounds))modal.style.setProperty(key.replace(/[A-Z]/g,c=>'-'+c.toLowerCase()),value,'important');
 modal.scrollTop=Math.max(0,modal.scrollTop);
}
window.addEventListener('resize',positionRoomSheet,{passive:true});
window.visualViewport?.addEventListener('resize',positionRoomSheet,{passive:true});
window.visualViewport?.addEventListener('scroll',positionRoomSheet,{passive:true});
let currentGiftPreviewCleanup=null;
function syncGiftSoundToggle(){
 const toggle=$('giftSoundToggle');if(!toggle)return;
 const enabled=window.RelaxiaGiftCinema?.soundEnabled?.()===true;
 toggle.setAttribute('aria-label',enabled?'كتم صوت الهدايا':'تشغيل صوت الهدايا');toggle.setAttribute('aria-pressed',String(enabled));
 toggle.innerHTML='<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M11 5 6 9H3v6h3l5 4zM15 8a6 6 0 0 1 0 8M18 5a10 10 0 0 1 0 14"/>'+(enabled?'':'<path d="m3 3 18 18"/>')+'</svg>';
}
$('giftSoundToggle').onclick=()=>{if(window.RelaxiaGiftCinema?.setSound){window.RelaxiaGiftCinema.setSound(!window.RelaxiaGiftCinema.soundEnabled());syncGiftSoundToggle()}};
function sheet(title){
 currentGiftPreviewCleanup?.();currentGiftPreviewCleanup=null;
 if(title!=='متجر الهدايا'){
  activeGiftRecipientSync=null;
 }
 // Dismiss the IME before opening every room menu, not just gifts.
 if(document.activeElement?.id==='text')document.activeElement.blur();
 const modal=$('sheet');
 const gallery=title==='متجر الهدايا';
 modal.classList.toggle('gift-store-open',gallery);
 document.body.classList.toggle('gift-gallery-visible',gallery);
 $('sheetTitle').textContent=gallery?'الهدايا':title;
 $('giftSheetSubtitle').hidden=!gallery;
 $('giftSoundToggle').hidden=!gallery||!window.RelaxiaGiftCinema;
 if(gallery)syncGiftSoundToggle();
 $('sheetBody').replaceChildren();
 if(!modal.open)modal.showModal();
 if(gallery){$('sheetTitle').tabIndex=-1;$('sheetTitle').focus({preventScroll:true})}
 positionRoomSheet();requestAnimationFrame(positionRoomSheet);
 modal.scrollTop=0;
 return $('sheetBody');
}
function button(box,label,fn,cls=''){const b=document.createElement('button');b.textContent=label;b.className=cls;b.onclick=async()=>{if(b.disabled)return;b.disabled=true;try{await fn()}catch(e){message(e)}finally{b.disabled=false}};box.appendChild(b);return b}
function note(box,text){const p=document.createElement('p');p.textContent=text;box.appendChild(p)}
function sectionHeading(box,title){const h=document.createElement('h3');h.className='room-setting-heading';h.textContent=title;box.append(h)}
// The owner-end modal is independent of the menus and media lifecycle. A cancel
// never invokes the control API; only an explicit confirm can submit one request.
function createRoomEndFlow({owner,dialog,confirmButton,cancelButton,status,mayOpen,beforeOpen,send,onEnded}){
 let pending=false,completed=false;
 function setPending(value){pending=value;confirmButton.disabled=value;cancelButton.disabled=value;dialog.setAttribute('aria-busy',String(value));confirmButton.textContent=value?'جارٍ الإنهاء…':'تأكيد';}
 function cancel(){if(pending||completed)return false;if(dialog.open)dialog.close();return true;}
 function open(){if(!owner||completed||!mayOpen())return false;if(dialog.open)return true;beforeOpen();status.textContent='';setPending(false);dialog.showModal();cancelButton.focus();return true;}
 async function confirm(){
  if(!owner||!dialog.open||pending||completed||!mayOpen())return;
  setPending(true);status.textContent='جارٍ طلب إنهاء البث من الخادم…';
  try{
   const result=await send();
   if(result?.status!=='ended')throw Error('end_not_confirmed');
   completed=true;status.textContent='تم إنهاء البث';
   if(dialog.open)dialog.close();onEnded();
  }catch(error){
   // Keep the room and controls intact on timeout or failure. A retry is an
   // explicit new confirmation, never an automatic duplicate request.
   status.textContent='لم نتلقّ تأكيد إنهاء البث. تحقق من الاتصال ثم أعد المحاولة أو ألغِ الطلب.';
  }finally{if(!completed)setPending(false);}
 }
 confirmButton.addEventListener('click',confirm);
 cancelButton.addEventListener('click',cancel);
 dialog.addEventListener('cancel',event=>{event.preventDefault();cancel();});
 return {open,cancel,confirm,isPending:()=>pending};
}
const roomEndFlow=createRoomEndFlow({owner:config.owner,dialog:$('liveEndDialog'),confirmButton:$('liveEndConfirm'),cancelButton:$('liveEndCancel'),status:$('liveEndStatus'),mayOpen:()=>!closed&&!leaving,beforeOpen:()=>{if($('sheet').open)$('sheet').close();if(document.activeElement?.id==='text')document.activeElement.blur()},send:()=>api({action:'end'}),onEnded:()=>{if(closed||leaving)return;if(window.LayaliLive)leave();else stop('انتهى البث')}});
window.relaxiaRequestEnd=()=>roomEndFlow.open();
window.relaxiaHandleEndBack=()=>{if(!$('liveEndDialog').open)return false;roomEndFlow.cancel();return true;};
function confirmActionSheet(title,explanation,action){
 const box=sheet(title);
 note(box,explanation);
 button(box,'إلغاء',()=>{$('sheet').close()});
 button(box,'تأكيد الإجراء',async()=>{await action();if($('sheet').open)$('sheet').close()},'danger');
}
function reportSheet(){
 const box=sheet('الإبلاغ عن البث');
 note(box,'وضح سبب البلاغ ليصل إلى فريق الإدارة. لن يُرسل شيء دون تأكيدك.');
 const input=document.createElement('textarea');
 input.id='reportReason';input.rows=4;input.maxLength=500;
 input.placeholder='اكتب سبب البلاغ (3 أحرف على الأقل)';
 input.setAttribute('aria-label','سبب البلاغ');
 input.addEventListener('input',()=>input.setCustomValidity(''));
 box.append(input);
 button(box,'إرسال البلاغ',async()=>{
  const reason=input.value.trim();
  if(reason.length<3){input.setCustomValidity('اكتب سببًا واضحًا لا يقل عن 3 أحرف');input.reportValidity();return}
  await api({action:'report',reason});
  $('sheet').close();$('status').textContent='وصل البلاغ إلى الإدارة';
 },'primary');
 button(box,'إلغاء',()=>{$('sheet').close()});
}
function commentNotice(text,isError=false){
 const el=$('commentNotice');if(!el)return;
 clearTimeout(commentNotice.timer);
 el.hidden=!text;el.textContent=text;el.classList.toggle('error',!!isError);
 if(text&&!isError&&text.startsWith('تم إرسال'))commentNotice.timer=setTimeout(()=>{el.hidden=true;el.textContent=''},2200);
}
function commentActionsSheet(comment){
 if(!state.manage_room)return;
 const box=sheet('إدارة التعليق');
 note(box,(comment.name||'مستخدم')+' · '+(comment.text||''));
 button(box,'تثبيت التعليق',async()=>{await api({action:'pin_comment',comment_id:comment.id});$('sheet').close();await refresh()});
 button(box,'حذف التعليق',()=>confirmActionSheet('حذف التعليق','سيُحذف التعليق من الغرفة بعد تأكيدك.',async()=>{await api({action:'delete_comment',comment_id:comment.id});await refresh()}),'danger');
}
$('closeSheet').onclick=()=>$('sheet').close();
$('sheet').addEventListener('close',()=>{
 // A deferred close event from a prior sheet must not clear the newly opened recipient view.
 if(!$('sheet').open){activeGiftRecipientSync=null;document.body.classList.remove('gift-gallery-visible')}
});$('sheet').addEventListener('click',e=>{if(e.target===$('sheet')&&!$('sheet').classList.contains('gift-store-open'))$('sheet').close()});
async function consent(mode){
 if(!window.LayaliLive?.requestPublishPermissions)return true;
 return new Promise(resolve=>{const timer=setTimeout(()=>{window.removeEventListener('publishpermissions',done);resolve(false)},60000);function done(e){clearTimeout(timer);window.removeEventListener('publishpermissions',done);resolve(e.detail===true)}window.addEventListener('publishpermissions',done);window.LayaliLive.requestPublishPermissions(mode)})
}
async function activateSeat(){if(activating)return;activating=true;try{const mode=(state.publish_sources||[]).includes('camera')?'video':'audio';if(!await consent(mode))throw Error('media_permission_required');const fresh=await api({action:'token'});state.can_publish=fresh.can_publish;state.publish_sources=fresh.publish_sources;if(!fresh.can_publish)throw Error('stage_unavailable');room.removeAllListeners();await room.disconnect();$('video').replaceChildren();document.querySelectorAll('audio').forEach(el=>el.remove());speaking=true;await connect(fresh.token);$('sheet').close()}catch(e){speaking=false;message(e)}finally{activating=false}}
function guestSheet(){
 const box=sheet('الضيوف · '+(state.speakers?.length||1)+' / '+config.maxSpeakers);
 for(const s of state.speakers||[]){note(box,s.name+' · '+(s.mode==='audio'?'صوت':'فيديو'));if(state.manage_room&&!s.owner)button(box,'إزالة '+s.name,()=>api({action:'seat_decision',user_id:s.user_id,approve:false}).then(refresh))}
 if(!config.owner){
  if(state.seat_status==='approved')button(box,speaking?'مغادرة مقعد الضيف':(config.mode==='audio'?'تشغيل الميكروفون بإذني':'تشغيل الميكروفون والكاميرا بإذني'),()=>speaking?api({action:'seat_leave'}).then(refresh):activateSeat(),'primary');
  else if(state.seat_status==='pending')note(box,'طلبك بانتظار موافقة صاحب البث.');
  else if(config.maxSpeakers>1){button(box,'طلب الانضمام صوتيًا',()=>api({action:'seat_request',mode:'audio'}).then(refresh));if(config.mode!=='audio')button(box,'طلب الانضمام بالفيديو',()=>api({action:'seat_request',mode:'video'}).then(refresh))}
 }
 if(state.manage_room){for(const p of state.seat_requests||[]){note(box,'طلب: '+p.name+' · '+(p.mode==='audio'?'صوت':'فيديو'));button(box,'قبول '+p.name,()=>api({action:'seat_decision',user_id:p.user_id,approve:true}).then(refresh));button(box,'رفض '+p.name,()=>api({action:'seat_decision',user_id:p.user_id,approve:false}).then(refresh))}}
 if(config.owner&&state.speakers?.length>=2)button(box,'إعداد منافسة PK',pkSheet);
}
function pkSheet(){const box=sheet('منافسة PK');note(box,'تحدٍّ بالنقاط من الهدايا المسددة فقط. لا توجد مراهنات أو جوائز مالية تلقائية.');if(state.pk?.active){button(box,'إنهاء المنافسة',()=>api({action:'pk_cancel'}).then(refresh));return}
 const members=[];for(const s of state.speakers||[]){note(box,s.name);const select=document.createElement('select');for(const [v,t] of [['0','الفريق الأول'],['1','الفريق الثاني'],['','دون مشاركة']]){const o=new Option(t,v);select.add(o)}select.value=s.owner?'0':'1';box.append(select);members.push([s.user_id,select])}
 const duration=document.createElement('select');for(const n of [60,180,300])duration.add(new Option((n/60)+' دقيقة',String(n)));box.append(duration);
 button(box,'بدء المنافسة',async()=>{const teams=[[],[]];for(const [id,el] of members)if(el.value!=='')teams[Number(el.value)].push(id);await api({action:'pk_start',teams,duration:Number(duration.value)});$('sheet').close();await refresh()},'primary')}
let chosenRoomMember=null;
function giftBalanceText(snapshot){
 const amount=snapshot.available_coins;
 return Number.isSafeInteger(amount)&&amount>=0?'الرصيد '+amount.toLocaleString('en-US'):'الرصيد غير متاح';
}
function giftSheet(preferredRecipientId=chosenRoomMember,selectedPerson=null){
 let selectedSeatId=Number.isInteger(preferredRecipientId)?preferredRecipientId:null;
 const box=sheet('متجر الهدايا');
 // Browsing is read-only. The actual server catalog, not the visual preview,
 // is the sole source of SKU, price, availability and gift payload.
 const grid=document.createElement('div');grid.className='gift-grid';grid.setAttribute('aria-label','الهدايا المتاحة');box.append(grid);
 const selection=document.createElement('section');selection.className='gift-selection';selection.hidden=true;box.append(selection);
 const target=document.createElement('small');target.className='gift-target-summary';target.setAttribute('role','status');target.setAttribute('aria-live','polite');
 const receiverRow=document.createElement('div');receiverRow.className='gift-receiver-row';receiverRow.append(target);selection.append(receiverRow);
 const recipientSelect=document.createElement('select');recipientSelect.className='gift-recipient-select';recipientSelect.setAttribute('aria-label','اختيار مستلم الهدية');recipientSelect.hidden=true;selection.append(recipientSelect);
 const chooseRecipient=button(receiverRow,'تغيير',()=>{recipientSelect.hidden=!recipientSelect.hidden;if(!recipientSelect.hidden)recipientSelect.focus()},'gift-recipient-toggle');chooseRecipient.setAttribute('aria-label','تغيير مستلم الهدية');
 function eligibleRecipients(snapshot){
  const members=[...(snapshot.speakers||[]),...(snapshot.participants_visible||[])];
  return [...new Map(members.filter(s=>Number.isInteger(s.user_id)&&s.user_id!==config.userId&&typeof s.name==='string').map(s=>[s.user_id,s])).values()];
 }
 function recipientOf(snapshot){
  const speakers=[...(snapshot.speakers||[]),...(snapshot.participants_visible||[])];
  const host=speakers.find(s=>s.owner)||null;
  const chosen=selectedSeatId==null?host:(speakers.find(s=>s.user_id===selectedSeatId)||(snapshot.audience_next&&selectedPerson?.user_id===selectedSeatId?selectedPerson:null));
  // Never silently redirect a seat gift to the host after its recipient leaves.
  return chosen&&chosen.user_id!==config.userId?chosen:null;
 }
 function updateRecipients(snapshot){
  if(!target.isConnected)return;
  const receiver=recipientOf(snapshot),members=eligibleRecipients(snapshot);
  if(receiver){target.textContent='إلى '+receiver.name;target.classList.remove('gift-target-unavailable')}
  else{target.textContent=selectedSeatId!=null?'غادر صاحب المقعد؛ اختر مستلمًا جديدًا.':'اختر مستلمًا؛ لا يمكنك إرسال هدية لنفسك.';target.classList.add('gift-target-unavailable')}
  chooseRecipient.disabled=members.length===0||sendingGift;
  const key=JSON.stringify(members.map(m=>[m.user_id,m.name]));
  if(recipientSelect.dataset.members!==key){recipientSelect.dataset.members=key;recipientSelect.replaceChildren(new Option('اختر مستلمًا',''));for(const member of members)recipientSelect.add(new Option(member.name,String(member.user_id)))}
  recipientSelect.value=receiver?String(receiver.user_id):'';
  refreshChoice();
 }
 recipientSelect.onchange=()=>{const chosen=eligibleRecipients(state).find(p=>String(p.user_id)===recipientSelect.value);if(!chosen||sendingGift)return;selectedSeatId=chosen.user_id;selectedPerson=null;readyFingerprint=null;recipientSelect.hidden=true;updateRecipients(state)};
 const catalog=(Array.isArray(state.gift_catalog)?state.gift_catalog:[]).filter(g=>/^gift_[a-z_]+$/.test(g.code)&&Number.isSafeInteger(g.price_cents)&&g.price_cents>0&&typeof g.name==='string').sort((a,b)=>a.price_cents-b.price_cents);
 let selected=null,comboCount=1,readyFingerprint=null,sendingGift=false,lastPreview=null;
 // Keep the optional preview available to the room's existing code but do not
 // consume the gallery's vertical space or autoplay audio on selection.
 const preview=document.createElement('div');preview.className='gift-preview';preview.hidden=true;box.append(preview);
 const previewArt=document.createElement('div');previewArt.className='gift-preview-art';preview.append(previewArt);
 const picker=document.createElement('div');picker.className='gift-combo-picker';selection.append(picker);
 const counts=document.createElement('div');counts.className='gift-combo-counts';counts.setAttribute('aria-label','عدد الهدايا');picker.append(counts);
 const checkout=document.createElement('div');checkout.className='gift-checkout';selection.append(checkout);
 const summary=document.createElement('div');summary.className='gift-checkout-summary';checkout.append(summary);
 const confirmation=document.createElement('p');confirmation.className='gift-confirm-hint';checkout.append(confirmation);
 const send=document.createElement('button');send.type='button';send.className='primary gift-send';checkout.append(send);
 send.onclick=async()=>{
  const recipient=recipientOf(state);
  if(sendingGift||send.disabled||!selected||!recipient)return;
  const total=selected.price_cents*comboCount;
  if(!Number.isSafeInteger(total)||total<=0||total>1000000){message(Error('invalid_gift_combo'));return}
  // Identical two-step confirmation, exact server price and idempotency key.
  const fingerprint=selected.code+':'+recipient.user_id+':'+selected.price_cents+':'+comboCount;
  if(readyFingerprint!==fingerprint){readyFingerprint=fingerprint;refreshChoice();return}
  if(giftPending&&giftPending!==fingerprint){message(Error('pending_gift_retry'));return}
  sendingGift=true;giftPending=fingerprint;giftKey=giftKey||crypto.randomUUID();refreshChoice();
  try{
   const result=await api({action:'gift',gift_code:selected.code,recipient_id:recipient.user_id,
       price_cents:selected.price_cents,combo_count:comboCount,confirmed:true,request_key:giftKey});
   giftKey=null;giftPending=null;readyFingerprint=null;
   drawState(result);$('sheet').close();
  }catch(error){
   if(['insufficient_balance','price_confirmation_required','gift_unavailable','invalid_gift_combo','payment_request_conflict'].includes(error.message)){
    giftKey=null;giftPending=null;readyFingerprint=null;
   }
   message(error);
  }finally{sendingGift=false;refreshChoice()}
 };
 const footer=document.createElement('div');footer.className='gift-bottom';box.append(footer);
 const tabs=document.createElement('div');tabs.className='gift-tabs';tabs.setAttribute('aria-label','أقسام الهدايا');footer.append(tabs);
 const balance=document.createElement('div');balance.id='giftBalance';balance.className='gift-balance';balance.textContent=giftBalanceText(state);footer.append(balance);
 function staticArtwork(container,gift){
  const icon=document.createElement('img');icon.className='gift-webp';icon.alt='';icon.loading='lazy';icon.decoding='async';
  const unavailable=()=>{container.classList.add('gift-art-unavailable');container.replaceChildren(document.createTextNode('الصورة غير متاحة'))};
  // Only the exact same-origin catalog artwork path (licensed static icon).
  if(typeof gift.icon_url!=='string'||gift.icon_url!=='/static/core/gifts/icons/'+gift.code+'.webp'){unavailable();return}
  icon.onerror=unavailable;icon.src=gift.icon_url;container.append(icon);
 }
 function refreshChoice(){
  const cost=selected?selected.price_cents*comboCount:0;
  const recipient=recipientOf(state),current=selected&&recipient?selected.code+':'+recipient.user_id+':'+selected.price_cents+':'+comboCount:null;
  if(readyFingerprint!==current)readyFingerprint=null;
  selection.hidden=!selected;
  summary.textContent=selected?selected.name+' ×'+comboCount+' · '+cost.toLocaleString('ar')+' كوين':'';
  send.textContent=sendingGift?'جارٍ الإرسال…':!recipient?'اختر مستلمًا':readyFingerprint===current?'إرسال الآن':'مراجعة الإرسال';
  send.disabled=sendingGift||!selected||!recipient||cost>1000000||(giftPending&&giftPending!==current);
  chooseRecipient.disabled=sendingGift||!eligibleRecipients(state).length;recipientSelect.disabled=sendingGift;
  confirmation.hidden=!(current!==null&&readyFingerprint===current);
  confirmation.textContent=confirmation.hidden?'':'تأكيد '+selected.name+' إلى '+recipient.name+' · '+cost.toLocaleString('ar')+' كوين.';
  if(selected?.code!==lastPreview){previewArt.replaceChildren();if(selected)staticArtwork(previewArt,selected);lastPreview=selected?.code||''}
  for(const el of grid.children){el.setAttribute('aria-pressed',String(el.dataset.giftCode===selected?.code));if(el.tagName==='BUTTON')el.disabled=sendingGift}
  for(const el of counts.children){el.setAttribute('aria-pressed',String(Number(el.dataset.comboCount)===comboCount));el.disabled=sendingGift}
 }
 for(const n of [1,10,66,99]){const b=button(counts,'×'+n,()=>{comboCount=n;refreshChoice()});b.dataset.comboCount=String(n)}
 function render(category){
  if(sendingGift)return;
  grid.replaceChildren();grid.scrollTop=0;
  for(const tab of tabs.children)tab.setAttribute('aria-pressed',String(tab.dataset.category===category));
  const filtered=catalog.filter(g=>category==='all'||g.category===category);
  if(selected&&!filtered.some(g=>g.code===selected.code)){selected=null;comboCount=1;readyFingerprint=null}
  for(const g of filtered){
   const b=document.createElement('button');b.type='button';b.className='gift-card '+g.effect;
   b.dataset.giftCode=g.code;b.setAttribute('aria-label',g.name+' · '+g.price_cents+' كوين');
   b.onclick=()=>{if(sendingGift)return;selected=g;comboCount=1;readyFingerprint=null;recipientSelect.hidden=true;refreshChoice()};
   const medallion=document.createElement('span');medallion.className='gift-medallion';staticArtwork(medallion,g);
   const name=document.createElement('strong');name.textContent=g.name;
   const price=document.createElement('small');price.className='gift-price';price.textContent=g.price_cents.toLocaleString('en-US');
   const coin=document.createElement('span');coin.className='gift-price-coin';coin.setAttribute('aria-hidden','true');price.append(coin);
   b.append(medallion,name,price);grid.append(b);
  }
  if(!filtered.length)note(grid,'لا توجد هدايا متاحة في هذا القسم.');refreshChoice();
 }
 for(const [key,label] of [['all','الكل'],['simple','سريعة'],['animated','متحركة'],['luxury','فاخرة']]){const tab=button(tabs,label,()=>render(key));tab.dataset.category=key}
 render('all');activeGiftRecipientSync=updateRecipients;updateRecipients(state);
}
function drawAudioSeats(result){
 const box=$('audioStage'),speakers=result.speakers||[],capacity=result.max_speakers||config.maxSpeakers||9;
 // The host is fixed in the first RTL slot. Approved guest seats must retain
 // their assigned number even when another speaker leaves or a slot is locked.
 const positions=Array(capacity).fill(null);
 positions[0]=speakers.find(s=>s.owner)||null;
 for(const guest of speakers.filter(s=>!s.owner)){
  let slot=Number(guest.seat_number);
  if(!Number.isInteger(slot)||slot<1||slot>=capacity||positions[slot]){
   slot=positions.findIndex((value,i)=>i>0&&!value);
  }
  if(slot>0&&slot<capacity)positions[slot]=guest;
 }
 box.style.setProperty('--guest-rows',String(Math.ceil((capacity-1)/4)));
 const signature=JSON.stringify([capacity,positions.map(s=>s&&[s.identity,s.name,s.owner,s.avatar_url,s.selected_frame,s.level,s.seat_number]),result.room_settings?.locked_seat_numbers||[]]);
 if(signature===audioSeatSignature&&box.querySelectorAll('.audio-seat').length===capacity){
  box.querySelectorAll('.audio-seat[data-identity]').forEach(item=>item.classList.toggle('speaking',activeSpeakerIds.has(item.dataset.identity)));
  return;
 }
 audioSeatSignature=signature;
 box.classList.add('seat-grid');box.classList.toggle('solo-room',capacity===1);
 const nodes=document.createDocumentFragment();
 for(let i=0;i<capacity;i++){
  const speaker=positions[i],item=document.createElement('button');item.type='button';item.className='audio-person audio-seat';
  item.dataset.seatNumber=String(i);
  item.classList.toggle('seat-locked',(result.room_settings?.locked_seat_numbers||[]).includes(i));
  // Occupied seat = choose gift recipient and open store; empty seat = request mic.
  item.onclick=speaker&&speaker.user_id!==config.userId
   ?()=>giftSheet(speaker.user_id)
   :guestSheet;
  if(speaker){
   item.dataset.userId=String(speaker.user_id);item.dataset.seatNumber=String(speaker.seat_number||i);item.dataset.identity=speaker.identity;item.classList.toggle('speaking',activeSpeakerIds.has(speaker.identity));item.classList.toggle('host-seat',!!speaker.owner);
   item.setAttribute('aria-label',speaker.name+(speaker.owner?' · صاحب الغرفة':'')+(speaker.user_id!==config.userId?' · إهداء':''));
   if(speaker.user_id!==config.userId)item.title='إرسال هدية إلى '+speaker.name;
   const waves=document.createElement('div');waves.className='audio-waves';waves.setAttribute('aria-hidden','true');
   for(let n=0;n<3;n++)waves.append(document.createElement('span'));item.append(waves);
   const portrait=document.createElement('span');
   portrait.className='room-portrait';
   renderPortrait(portrait,speaker);
   item.append(portrait);
   const label=document.createElement('span');label.className='audio-name';label.textContent=speaker.name;item.append(label);
   const role=document.createElement('small');role.textContent=speaker.owner?'المضيف':(speaker.level?'Lv '+speaker.level:'');item.append(role);
  }else{
   item.disabled=item.classList.contains('seat-locked');
   item.classList.add('empty-seat');item.dataset.seatNumber=String(i);
   item.setAttribute('aria-label','مقعد '+i+(item.classList.contains('seat-locked')?' مقفل':' · طلب الميكروفون'));
   const circle=document.createElement('span');circle.className='seat-plus';circle.setAttribute('aria-hidden','true');circle.innerHTML='<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 10v2a7 7 0 0 0 11.3 5.5M12 19v2M8.5 21h7M19 11v6M16 14h6"/></svg>';
   if(item.disabled)circle.innerHTML='<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6"><rect x="5" y="10" width="14" height="11" rx="3"/><path d="M8 10V7a4 4 0 0 1 8 0v3"/></svg>';
   // Empty seats show one clear action; the seat number remains in aria-label.
   item.append(circle);
  }
  nodes.append(item);
 }
 box.replaceChildren(nodes);
}
function updateQuickMic(){
 const button=$('micQuick');if(!button)return;
 // Viewers already have the guest seat button. Only speakers need a quick mic.
 button.hidden=config.mode!=='audio'&&!speaking;
 if(config.mode==='audio')window.LayaliLive?.roomMicStatus?.(speaking?(muted?'مكتوم':'المايك مفتوح'):(state.seat_status==='pending'?'طلب قيد الانتظار':'مستمع'));
 setMediaControlIcon(button,'mic',muted);
 button.setAttribute('aria-pressed',String(speaking&&!muted));
 button.setAttribute('aria-label',speaking?(muted?'تشغيل الميكروفون':'كتم الميكروفون'):'المقاعد وطلب التحدث');
}

function peopleSheet(){
 const box=sheet('المشاهدون والمشرفون');
 for(const p of state.participants||[]){
  note(box,p.name);
  if(state.manage_room)button(box,'حظر '+p.name,async()=>{
   if(confirm('حظر هذا المستخدم من البث؟')){await api({action:'ban',user_id:p.user_id});await refresh()}
  },'danger');
  if(config.owner&&state.manage_room){
   const isMod=state.moderator_ids?.includes(p.user_id);
   button(box,(isMod?'إزالة إشراف ':'تعيين مشرف ')+p.name,()=>api({action:'set_moderator',user_id:p.user_id,enabled:!isMod}).then(refresh))
  }
 }
}
function moreSheet(){
 const box=sheet('إعدادات وأدوات البث');
 sectionHeading(box,'الصوت والفيديو');
 note(box,config.mode==='audio'?'إدارة الصوت والمشاركين في الغرفة':'إدارة الميكروفون والكاميرا وجودة الإرسال');
 if(roomMusic?.allowed())button(box,'إضافة موسيقى من الهاتف',roomMusicSheet);
 if(config.mode==='audio'&&!config.owner&&hasRemoteRoomMusic())button(box,roomMusicMuted?'تشغيل الموسيقى':'كتم الموسيقى فقط',()=>{roomMusicMuted=!roomMusicMuted;for(const el of document.querySelectorAll('audio[data-room-music]'))el.muted=speakerMuted||roomMusicMuted;moreSheet()});
 if(config.mode==='audio')button(box,speakerMuted?'تشغيل صوت الغرفة':'كتم صوت الغرفة',()=>{$('sheet').close();$('speaker').click()});
 if(speaking){
  button(box,muted?'تشغيل ميكروفوني':'كتم ميكروفوني',()=>{$('sheet').close();$('mute').click()});
  if((state.publish_sources||[]).includes('camera')){
   button(box,cameraOff?'تشغيل الكاميرا':'إيقاف الكاميرا',()=>{$('sheet').close();$('camera').click()});
   button(box,'تبديل الكاميرا',()=>{$('sheet').close();$('switch').click()});
   button(box,'جودة الفيديو · '+quality+'p',qualitySheet);
  }
 }
 button(box,'المقاعد وطلبات التحدث',guestSheet);
 sectionHeading(box,'المؤثرات والهدايا');
 if(window.RelaxiaGiftCinema){
  button(box,window.RelaxiaGiftCinema.soundEnabled()?'كتم أصوات الهدايا':'تشغيل أصوات الهدايا',()=>{
   const next=window.RelaxiaGiftCinema.setSound(!window.RelaxiaGiftCinema.soundEnabled());
   const message=document.createElement('p');
   message.textContent=next?'تم تشغيل أصوات الهدايا.':'تم كتم أصوات الهدايا.';
   box.append(message);
   $('sheet').close();
  });
 }
 sectionHeading(box,'التعليقات والتفاعل');
 button(box,commentsVisible?'إخفاء التعليقات':'إظهار التعليقات',()=>{
  commentsVisible=!commentsVisible;
  document.body.classList.toggle('comments-hidden',!commentsVisible);
  $('messages').hidden=!commentsVisible;
  $('pinned').hidden=!commentsVisible||!state.pinned_comment;$('sheet').close()
 });
 if(window.innerWidth<=380)button(box,'الرموز التعبيرية',()=>{$('sheet').close();$('emojiBtn').click()});
 button(box,state.liked?'أعجبك هذا البث':'إعجاب بالبث',()=>api({action:'like'}).then(refresh));
 if(!config.owner)button(box,state.following?'إلغاء متابعة المضيف':'متابعة المضيف',()=>requestRoomFollow(config.ownerId,!state.following));
 button(box,'مشاركة الغرفة',()=>{$('sheet').close();$('share').click()});
 sectionHeading(box,'الإدارة والمعلومات');
 if(state.manage_room)button(box,'المشاهدون والمشرفون',peopleSheet);
 if(config.owner&&state.speakers?.length>=2)button(box,'منافسة PK',pkSheet);
 button(box,'إحصائيات البث',()=>{
  const b=sheet('إحصائيات البث');
  note(b,$('viewers').title);note(b,'مدة البث: '+$('liveElapsed').textContent);
  note(b,'الإعجابات: '+(state.likes||0));
  note(b,'قيمة الهدايا: '+(state.gift_total_cents||0));
  if(config.owner)note(b,'حصة مستلمي الهدايا المستحقة: '+(state.earned_cents||0));
  for(const p of state.top_supporters||[])note(b,p.name+' · '+p.total);
 });
 sectionHeading(box,'الاتصال والجودة');
 button(box,'حالة الاتصال',()=>{
  const b=sheet('حالة الاتصال');
  const connected=room?.state===ConnectionState.Connected;
  note(b,'حالة الغرفة: '+(connected?'متصل':'غير متصل أو يعيد الاتصال'));
  if(config.owner||speaking)note(b,'نشر الصوت أو الفيديو: '+(mediaReady?'جاهز':'قيد التجهيز أو متوقف'));
  note(b,'إعدادات الصوت: '+(speakerMuted?'صوت الغرفة مكتوم':'صوت الغرفة يعمل'));
  if(!connected)button(b,'إعادة محاولة الاتصال',()=>{$('sheet').close();$('reconnectAction').click()},'primary');
 });
 sectionHeading(box,'السلامة');
 button(box,'الإبلاغ عن البث',reportSheet);
 if(config.owner)button(box,'إنهاء البث للجميع',()=>roomEndFlow.open(),'danger');
}
const followPending=new Set();
async function requestRoomFollow(userId,following){
 if(!Number.isInteger(userId)||userId===config.userId||typeof following!=='boolean'||followPending.has(userId))return null;
 followPending.add(userId);
 try{const result=await api(userId===config.ownerId?{action:'follow',following}:{action:'follow_member',user_id:userId,following});drawState(result);return result}
 finally{followPending.delete(userId)}
}
window.requestRoomFollow=requestRoomFollow;
function qualitySheet(){const box=sheet('جودة الفيديو');note(box,'تتكيّف جودة النقل تلقائيًا. 1080p تعتمد على الكاميرا والجهاز والشبكة.');for(const q of [360,720,1080])button(box,q+'p',async()=>{const track=room.localParticipant.getTrackPublication(Track.Source.Camera)?.track;if(!track)throw Error('camera_unavailable');await track.restartTrack({resolution:{width:Math.round(q*16/9),height:q,frameRate:q===360?20:30},facingMode:facing});quality=q;$('sheet').close()})}
function playEffects(){
 if(effectBusy||!giftQueue.length||closed||leaving)return;
 effectBusy=true;
 const g=giftQueue.shift(),box=$('giftEffect');
 box.replaceChildren();
 const effect=['simple','animated','depth'].includes(g.effect)?g.effect:'simple';
 box.className='gift-show gift-cinematic '+effect;
 if(effect==='depth')box.classList.add('gift-fullscreen');
 const activeSeat=(state.speakers||[]).find(s=>Number.isInteger(g.recipient_id)?s.user_id===g.recipient_id:s.name===g.recipient);
 const targetSeat=activeSeat&&Array.from(document.querySelectorAll('#audioStage .audio-seat[data-identity]'))
  .find(el=>el.dataset.identity===activeSeat.identity);
 if(targetSeat)targetSeat.classList.add('gift-seat-glow');
 box.hidden=false;
 let dispose=null;
 try{
  if(window.RelaxiaGiftCinema){
   dispose=window.RelaxiaGiftCinema.play(box,g);
  }else{
   const fallback=document.createElement('strong');
   fallback.className='gift-cinema-fallback';
   fallback.textContent=g.sender+' أرسل '+g.name+' إلى '+g.recipient;
   box.append(fallback);
  }
 }catch(error){
  console.warn('Gift animation unavailable',error);
  const fallback=document.createElement('strong');
  fallback.textContent=g.sender+' أرسل '+g.name;
  box.append(fallback);
 }
 const reduced=window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
 const duration=reduced?850:Math.max(effect==='simple'?1700:effect==='depth'?3400:2600,window.RelaxiaGiftCinema?.durationMs?.(g.code)||0);
 setTimeout(()=>{
  dispose?.();box.replaceChildren();box.hidden=true;
  if(targetSeat)targetSeat.classList.remove('gift-seat-glow');
  effectBusy=false;
  playEffects();
 },duration);
}
function identityLabel(user){
 const parts=[user.name];
 if(Number.isInteger(user.level)&&user.level>0)parts.push('Lv '+user.level);
 if(user.vip_tier>0)parts.push('VIP '+user.vip_tier);
 if(user.identity_verified)parts.push('✓');
 return parts.join(' · ');
}

// Aperture centres and radii are measured in the Android frame atlas cells.
const frameOpenings=[[.5488,.4829,.3149],[.5341,.4888,.3054],[.4996,.518,.2887],
 [.4531,.496,.2789],[.4393,.5042,.292],[.5358,.4702,.276],[.5284,.4652,.269],
 [.4773,.4833,.2772],[.4539,.4785,.258],[.4342,.4766,.2601]];
function renderPortrait(node,user){
 const key=JSON.stringify([user.name,user.avatar_url,user.selected_frame]);
 if(node.dataset.portrait===key)return;
 node.dataset.portrait=key;
 node.classList.add('room-portrait');
 const face=document.createElement('span');
 face.className='portrait-face';
 face.setAttribute('aria-hidden','true');
 node.replaceChildren(face);
 if(/^https:\/\//.test(user.avatar_url)){
  const photo=document.createElement('img');
  photo.alt='';
  photo.onerror=()=>photo.remove();
  photo.src=user.avatar_url;
  face.append(photo);
 }
 const index=(user.selected_frame-110)/10;
 const opening=frameOpenings[index];
 if(!opening)return;
 const [x,y,radius]=opening;
 face.style.left=(x*100)+'%';
 face.style.top=(y*100)+'%';
 face.style.width=(radius*205)+'%';
 const ornament=document.createElement('span');
 ornament.className='portrait-frame';
 ornament.style.backgroundPosition=(index%5*25)+'% '+(Math.floor(index/5)*100)+'%';
 node.append(ornament);
}
function formatElapsed(ms){const n=Math.max(0,Math.floor(ms/1000)),parts=[Math.floor(n/3600),Math.floor(n/60)%60,n%60];return parts.map(v=>String(v).padStart(2,'0')).join(':')}
function updateTelemetry(){
 const now=Date.now(),connected=room?.state===ConnectionState.Connected,stale=!telemetryReceivedAt||now-telemetryReceivedAt>10000||(Number.isFinite(Date.parse(state.viewers_checked_at))&&now+serverOffset-Date.parse(state.viewers_checked_at)>12000),count=state.viewers;
 const known=Number.isInteger(count)&&count>=0;
 const strip=$('viewerPortraits'),people=(Array.isArray(state.participants_visible)?state.participants_visible:[]).filter(p=>p.connected===true&&p.user_id!==config.ownerId).slice(0,2),key=JSON.stringify(people.map(p=>[p.user_id,p.avatar_url]));
 if(strip&&key!==audiencePortraitKey){audiencePortraitKey=key;strip.replaceChildren(...people.map(p=>{const el=document.createElement('span');el.className='viewer-portrait';if(/^https:\/\//.test(p.avatar_url||'')){const img=document.createElement('img');img.alt='';img.src=p.avatar_url;img.onerror=()=>img.remove();el.append(img)}return el}));}
 if(strip)strip.hidden=stale||!connected||!people.length;
 $('viewerCount').textContent=known?String(count):'—';
 $('viewers').classList.toggle('telemetry-stale',stale||!connected);
 $('viewers').title=known?(stale||!connected?'آخر عدد معروف: ':'المتصلون دون المضيف: ')+count:'لم يصل العدد بعد';
 $('viewers').setAttribute('aria-label',$('viewers').title);
 const phase=!telemetryReceivedAt?'جارٍ البدء':stale||!connected||state.status==='reconnecting'?'غير مستقر':state.status==='active'?'مباشر':'جارٍ البدء';
 $('livePhase').textContent=phase; $('livePhase').parentElement.classList.toggle('telemetry-stale',phase!=='مباشر');
 const start=Date.parse(state.started_at),elapsed=Number.isFinite(start)&&Number.isFinite(serverOffset)?now+serverOffset-start:NaN;
 $('liveElapsed').textContent=Number.isFinite(elapsed)&&!stale?formatElapsed(elapsed):'—';
}
setInterval(updateTelemetry,1000);
function chatRows(result){
 const comments=(Array.isArray(result.comments)?result.comments:[]).filter(c=>Number.isInteger(c.id)).map(c=>({...c,kind:'comment',chatKey:'comment:'+c.id}));
 const gifts=(Array.isArray(result.confirmed_gift_chat)?result.confirmed_gift_chat:[]).filter(g=>g.settled===true&&Number.isInteger(g.id)&&Number.isInteger(g.sender_id)&&Number.isInteger(g.recipient_id)&&Number.isSafeInteger(g.created_at_ms)&&typeof g.name==='string'&&g.sender_identity?.user_id===g.sender_id&&g.recipient_identity?.user_id===g.recipient_id).map(g=>({...g,kind:'gift',chatKey:'gift:'+g.id}));
 // Independent ID namespaces, server timestamps, bounded read-only aggregation.
 const unique=new Map([...comments,...gifts].map(row=>[row.chatKey,row]));
 return Array.from(unique.values()).sort((a,b)=>(Number(a.created_at_ms)||0)-(Number(b.created_at_ms)||0)||a.chatKey.localeCompare(b.chatKey)).slice(-75);
}
function reconcileComments(result){
 const box=$('messages'), comments=chatRows(result), signature=JSON.stringify([!!result.manage_room,comments]);
 if(lastComments===signature)return;lastComments=signature;
 const bottom=box.scrollHeight-box.clientHeight-box.scrollTop<38;
 const bounds=box.getBoundingClientRect(),oldRows=Array.from(box.querySelectorAll('[data-chat-key]'));
 const anchor=oldRows.find(el=>el.getBoundingClientRect().bottom>bounds.top),anchorId=anchor?.dataset.chatKey,anchorTop=anchor?.getBoundingClientRect().top;
 const oldById=new Map(oldRows.map(el=>[el.dataset.chatKey,el]));
 const ids=new Set(comments.map(c=>c.chatKey));
 oldRows.forEach(el=>{if(!ids.has(el.dataset.chatKey))el.remove()});
 box.querySelector('.comment-empty')?.remove();
 let cursor=box.firstChild;
 for(const c of comments){
  const key=c.chatKey,version=JSON.stringify([!!result.manage_room,c]);
  let node=oldById.get(key);
  if(!node||node.dataset.version!==version){
   const p=document.createElement('div');p.className='comment-bubble';const av=document.createElement('div');av.className='comment-avatar';
   const person=c.kind==='gift'?c.sender_identity:c;renderPortrait(av,person);
   const body=document.createElement('div');body.className='comment-body';const name=document.createElement('span');name.className='comment-author';name.textContent=person.name;
   if(Number.isInteger(person.level)&&person.level>0){const badge=document.createElement('small');badge.className='public-level';badge.textContent='Lv '+person.level;name.append(badge)}
   if(person.vip_tier>0)name.append(' VIP '+person.vip_tier);
   if(person.identity_verified)name.append(' ✓');
   name.append(' · ');body.append(name);p.dataset.userId=String(person.user_id);p.dataset.chatKey=key;p.append(av,body);
   if(c.kind==='gift'){
    p.classList.add('confirmed-gift-chat');p.dataset.giftEventId=String(c.id);
    const announcement=document.createElement('span');announcement.className='confirmed-gift-description';announcement.textContent='أرسل '+c.name+' ×'+Math.max(1,Number(c.combo_count)||1)+' إلى '+c.recipient_identity.name;body.append(announcement);
    const poster=window.RelaxiaGiftCinema?.posterUrl?.(c.code);
    if(poster){const art=document.createElement('img');art.className='confirmed-gift-art';art.src=poster;art.alt='';art.loading='lazy';art.onerror=()=>art.remove();p.append(art)}
   }else{
    body.append(document.createTextNode(c.text));p.dataset.commentId=String(c.id);
    if(result.manage_room){const manage=document.createElement('button');manage.type='button';manage.className='comment-actions';manage.textContent='⋯';manage.setAttribute('aria-label','إدارة تعليق '+(c.name||''));manage.onclick=()=>commentActionsSheet(c);p.append(manage)}
   }
   p.dataset.version=version;
   if(node){if(cursor===node)cursor=p;node.replaceWith(p)}node=p;
  }
  if(node!==cursor)box.insertBefore(node,cursor);
  cursor=node.nextSibling;
 }
 if(!comments.length){const blank=document.createElement('p');blank.className='comment-empty';blank.textContent='لا توجد تعليقات بعد · ابدأ الحوار';box.append(blank)}
 if(bottom)box.scrollTop=box.scrollHeight;
 else if(anchorId){const target=Array.from(box.children).find(el=>el.dataset.chatKey===anchorId);if(target)box.scrollTop+=target.getBoundingClientRect().top-anchorTop}
}
function drawState(result){state=result;telemetryReceivedAt=Date.now();updateRoomMusic();
 if(config.mode==='audio')$('stage').dataset.theme=result.room_settings?.room_theme||'royal';
 if($('sheet')?.open&&$('sheet').classList.contains('gift-store-open')&&activeGiftRecipientSync)activeGiftRecipientSync(result);
 const wallet=document.getElementById('giftBalance');if(wallet)wallet.textContent=giftBalanceText(result);updateQuickMic();document.querySelectorAll('.tile').forEach(t=>{const speaker=result.speakers?.find(s=>s.identity===t.dataset.identity);if(speaker)t.querySelector('small').textContent=speaker.name});serverOffset=Date.parse(result.server_time)-Date.now();updateTelemetry();$('follow').textContent=config.mode==='audio'&&config.owner?'المتابعون':result.following?'تتابعه':'متابعة +';const host=result.speakers?.[0];$('badge').textContent=host&&Number(host.level)>0?('المستوى '+Math.floor(Number(host.level))+(host.vip?' · VIP':'')):(host?.vip?'VIP':'');
 if(host){
  $('name').textContent=host.name;
  renderPortrait($('profile').querySelector('.identity-avatar-ring'),host);
 }
 const headerLevel=$('hostLevel');
 if(headerLevel){
  const level=host&&Number(host.level)>=1?Math.floor(Number(host.level)):0;
  headerLevel.hidden=!level&&!host?.vip;
  headerLevel.textContent=level?'المستوى '+level+(host.vip?' · VIP':''):'VIP';
 }
 const requestMic=$('requestMic');
 if(requestMic){
  requestMic.hidden=!!speaking;
  requestMic.textContent=result.seat_status==='pending'?'طلب الانضمام قيد المراجعة':'طلب الانضمام';
 }
 reconcileComments(result);
 $('pinned').hidden=!result.pinned_comment||!commentsVisible;if(result.pinned_comment)$('pinned').textContent='مثبّت · '+result.pinned_comment.name+': '+result.pinned_comment.text;
 $('goal').hidden=!result.gift_goal_cents;if(result.gift_goal_cents){if($('goalText'))$('goalText').textContent=(result.gift_total_cents||0)+' / '+result.gift_goal_cents;if($('goalProgress'))$('goalProgress').style.width=Math.min(100,Math.round(((result.gift_total_cents||0)/result.gift_goal_cents)*100))+'%';else $('goal').textContent='هدف الهدايا '+(result.gift_total_cents||0)+' / '+result.gift_goal_cents;}
 $('pk').hidden=!result.pk;document.body.classList.toggle('has-pk',!!result.pk);if(result.pk){const pk=result.pk;const teams=pk.teams.map(team=>team.map(id=>result.speakers?.find(s=>s.user_id===id)?.name||'مشارك').join(' + '));$('pkTeams').replaceChildren();for(let i=0;i<2;i++){const span=document.createElement('span');span.title=teams[i];span.textContent=(i===0?'الفريق الأول':'الفريق الثاني')+' · '+pk.scores[i];$('pkTeams').append(span)}const total=pk.scores[0]+pk.scores[1];$('pkProgress').value=total?pk.scores[0]/total*100:50;pkClock()}
 if(config.mode==='audio')drawAudioSeats(result);
 for(const g of result.gift_events||[]){if(haveGiftBaseline&&g.id>latestGift){const previous=giftQueue.at(-1);if(previous&&Number.isInteger(g.sender_id)&&Number.isInteger(g.recipient_id)&&previous.sender_id===g.sender_id&&previous.recipient_id===g.recipient_id&&previous.code===g.code&&previous.effect===g.effect&&(Number(previous.combo_count)||1)+(Number(g.combo_count)||1)<=99){giftQueue[giftQueue.length-1]={...previous,combo_count:Math.max(1,Number(previous.combo_count)||1)+Math.max(1,Number(g.combo_count)||1),id:g.id};}else giftQueue.push(g);}latestGift=Math.max(latestGift,g.id)}haveGiftBaseline=true;giftQueue=giftQueue.slice(-12);playEffects();configurePublishing().catch(message);
}
function pkClock(){if(!state.pk)return;const pk=state.pk;const seconds=Math.max(0,Math.ceil((Date.parse(pk.ends_at)-Date.now()-serverOffset)/1000));$('pkTimer').textContent=pk.cancelled?'أُلغيت المنافسة':seconds>0?Math.floor(seconds/60)+':'+String(seconds%60).padStart(2,'0'):'انتهت المنافسة · '+(pk.scores[0]===pk.scores[1]?'تعادل':pk.scores[0]>pk.scores[1]?'الفريق الأول يتقدم':'الفريق الثاني يتقدم')}
setInterval(pkClock,1000);
async function refresh(){
 const result=await api();controlFailures=0;
 if(!['starting','active','reconnecting'].includes(result.status)){stop('انتهى البث');return}
 drawState(result);
 if(mediaRetryExhausted&&!mediaFault){$('connection').classList.remove('is-ready');$('status').textContent='تعذّر اتصال الوسائط. أعد المحاولة.';$('reconnectAction').hidden=false;return result;}
 if(result.status==='reconnecting'||result.status==='starting'){
  $('connection').classList.remove('is-ready');
  if(mediaFault){
   // Preserve the permission error; room heartbeat must not overwrite it.
   $('connection').classList.add('media-fault');
   $('retryMedia').hidden=false;
   $('reconnectAction').hidden=true;
  }else{
   if(!reconnectSince)reconnectSince=Date.now();
   const late=Date.now()-reconnectSince>=12000;
   $('status').textContent=result.status==='starting'?(late?'تأخر بدء البث. يمكنك إعادة الاتصال.':'الغرفة تبدأ الآن…'):(late?'صاحب البث يعيد الاتصال. أعد المحاولة.':'صاحب البث يعيد الاتصال…');
   $('reconnectAction').hidden=connecting||retrying||!late;
  }
 }else{
  reconnectSince=0;$('reconnectAction').hidden=!mediaRetryExhausted;
  if(!mediaFault&&room?.state===ConnectionState.Connected&&(!(config.owner||speaking)||mediaReady)){$('status').textContent='مباشر';$('connection').classList.add('is-ready')}else $('connection').classList.remove('is-ready');
 }
 return result;
}
async function poll(){while(!closed){
 try{await refresh()}
 catch(e){
  if(e.name==='MediaFailure'){mediaMessage(e);return}
  if(['broadcast_forbidden','broadcast_ended','live_authorization_required','admission_refunded'].includes(e.message)){stop('انتهت صلاحية البث');break}
  controlFailures++;roomMusic?.stop();
  if(!mediaFault){
   $('connection').classList.remove('is-ready');
   $('status').textContent='تعذّر تحديث الغرفة. نعيد المحاولة…';
   $('reconnectAction').hidden=!mediaRetryExhausted&&controlFailures<3;
  }
 }
 await new Promise(r=>setTimeout(r,3000))
}}
let sendingComment=false;
$('composer').onsubmit=async e=>{
 e.preventDefault();
 const input=$('text'),content=input.value.trim(),send=$('sendComment');
 if(sendingComment||!content)return;
 sendingComment=true;send.disabled=true;$('composer').classList.add('is-sending');
 commentNotice('جارٍ إرسال التعليق…');
 try{
  const result=await api({action:'comment',text:content});
  // Successful POST already contains the saved comment and latest room state.
  // A second fetch is unnecessary and may fail after a successful write.
  // Do not erase a second message typed while the first POST was in flight.
  if(input.value.trim()===content)input.value='';
  drawState(result);
  commentNotice('تم إرسال التعليق');
 }catch(error){
  const reason=error?.message||'';
  const detail=reason==='slow_down'?'أرسلت تعليقات كثيرة. حاول بعد قليل.'
   :reason==='live_authorization_required'?'انتهت صلاحية الغرفة؛ أعد الدخول دون دفع جديد.'
   :error?.name==='AbortError'?'انقطع الاتصال. تحقق من ظهور التعليق قبل إعادة المحاولة.'
   :'تعذر إرسال التعليق. احتفظنا بنصك؛ حاول مجددًا.';
  commentNotice(detail,true);
 }finally{
  sendingComment=false;send.disabled=false;$('composer').classList.remove('is-sending');
 }
};
$('text').setAttribute('enterkeyhint','send');
$('text').addEventListener('keydown',event=>{
 if(event.key==='Enter'&&!event.isComposing&&event.keyCode!==229){
  event.preventDefault();
  if(!$('sendComment').disabled){
   const form=$('composer');
   if(typeof form.requestSubmit==='function')form.requestSubmit($('sendComment'));
   else $('sendComment').click(); // Compatibility for older Android WebView.
  }
 }
});
$('text').addEventListener('input',()=>commentNotice(''));
$('text').addEventListener('focus',()=>{
 requestAnimationFrame(()=>{updateRoomViewport();syncRoomFooterMetrics()});
});
$('text').addEventListener('blur',()=>{
 document.body.classList.remove('ime-open','chat-focused');
 requestAnimationFrame(()=>{updateRoomViewport();syncRoomFooterMetrics()});
});
// Keep microphone and camera independent, including during rapid taps.
let micToggleBusy=false;
$('mute').onclick=async()=>{
 if(micToggleBusy||!speaking||!room?.localParticipant)return;
 micToggleBusy=true;
 const button=$('mute'),quick=$('micQuick');
 button.disabled=true;if(quick)quick.disabled=true;
 try{
  const targetEnabled=muted;
  const enabled=await RelaxiaMedia.setMicrophoneOnly(room.localParticipant,LivekitClient,targetEnabled);
  muted=!enabled;
  button.textContent=muted?'تشغيل الميكروفون':'كتم الميكروفون';
  button.setAttribute('aria-label',button.textContent);
  button.setAttribute('aria-pressed',String(!muted));
  updateQuickMic();
  // This is only feedback: the camera and its preview are never modified here.
  commentNotice(muted?'تم كتم الميكروفون · الفيديو مستمر':'تم تشغيل الميكروفون');
 }catch(error){
  if(error?.stage==='microphone_toggle'){
   $('connection').classList.remove('is-ready');
   $('status').textContent='الميكروفون غير جاهز؛ الفيديو لم يتوقف. أعد الاتصال إن استمرت المشكلة.';
  }else message(error);
 }finally{
  micToggleBusy=false;button.disabled=false;if(quick)quick.disabled=false;
 }
};
$('camera').onclick=async()=>{try{await room.localParticipant.setCameraEnabled(cameraOff);cameraOff=!cameraOff;$('camera').textContent=cameraOff?'تشغيل الفيديو':'إيقاف الفيديو';if(!cameraOff){const track=room.localParticipant.getTrackPublication(Track.Source.Camera)?.track;if(track)renderTrack(track,room.localParticipant,true)}else document.querySelectorAll('.tile').forEach(t=>{if(t.dataset.identity===room.localParticipant.identity)t.remove()});layout()}catch(e){message(e)}};
$('switch').onclick=async()=>{try{const next=facing==='user'?'environment':'user';await room.localParticipant.getTrackPublication(Track.Source.Camera)?.track?.restartTrack({facingMode:next});facing=next;document.querySelectorAll('.tile').forEach(t=>{if(t.dataset.identity===room.localParticipant.identity)t.querySelector('video').style.transform=facing==='user'?'scaleX(-1)':''})}catch(e){$('status').textContent='الكاميرا الأخرى غير متاحة'}};
$('exit').onclick=()=>{if(config.owner)roomEndFlow.open();else leave()};
$('speaker').onclick=async()=>{
 speakerMuted=!speakerMuted;updateSpeakerControl();
 for(const el of document.querySelectorAll('audio[data-live-remote]')){
  el.muted=speakerMuted||(roomMusicMuted&&el.dataset.roomMusic==='1');
  if(!speakerMuted)try{await el.play()}catch(e){speakerMuted=true;el.muted=true;updateSpeakerControl();$('status').textContent='تعذر تشغيل الصوت. تحقق من صوت الجهاز وأذونات الوسائط.';break}
 }
};
$('follow').onclick=()=>requestRoomFollow(config.ownerId,!state.following).catch(message);
if($('roomMusic'))$('roomMusic').onclick=roomMusicSheet;
$('gift').onclick=giftSheet;$('guests').onclick=guestSheet;
$('micQuick').onclick=()=>{if(speaking)$('mute').click();else guestSheet()};
if($('requestMic'))$('requestMic').onclick=()=>guestSheet();
$('more').onclick=()=>window.moreSheet();
$('share').onclick=async()=>{const text='انضم إلى بث '+config.ownerName+' «'+config.title+'» على Relaxia. افتح قسم البث المباشر وابحث عن عنوان البث. الدخول الخاص يتطلب تصريحًا.';try{if(window.LayaliLive?.shareLive){window.LayaliLive.shareLive(text);$('status').textContent='نُسخت دعوة البث؛ يمكنك إرسالها إلى أصدقائك.';}else if(navigator.share)await navigator.share({title:'Relaxia · مباشر',text});else if(navigator.clipboard){await navigator.clipboard.writeText(text);$('status').textContent='نُسخت دعوة البث'}else prompt('انسخ دعوة البث',text)}catch(e){if(e.name!=='AbortError')message(e)}};
$('reconnectAction').onclick=()=>{if(connecting||retrying)return;$('reconnectAction').hidden=true;reconnectSince=Date.now();reconnect()};
$('retryMedia').onclick=async()=>{if(activating)return;activating=true;try{if(!await consent(config.mode))throw new RelaxiaMedia.MediaFailure('camera_capture',{name:'NotAllowedError'});room?.removeAllListeners();await room?.disconnect();const fresh=await api({action:'token'});state.can_publish=fresh.can_publish;state.publish_sources=fresh.publish_sources;await connect(fresh.token)}catch(e){message(e)}finally{activating=false}};

const heartEmojis=['💜','💖','❤️','💕','✨'];
function spawnHeart(emoji){
  const layer=$('floatingHearts');
  if(!layer)return;
  const h=document.createElement('div');
  h.className='floating-heart';
  h.textContent=emoji||heartEmojis[Math.floor(Math.random()*heartEmojis.length)];
  h.style.right=(8+Math.random()*24)+'px';
  layer.appendChild(h);
  setTimeout(()=>h.remove(),2500);
}
$('stage')?.addEventListener('click',e=>{
  if(e.target.closest('button,input,form,dialog,#sheet,header,footer'))return;
  spawnHeart();
});
if(config.mode==='audio'){
 const mini=$('roomMini');
 if(mini&&window.LayaliLive?.minimizeRoom){mini.hidden=false;mini.onclick=()=>window.LayaliLive.minimizeRoom(config.title)}
 $('roomReact').onclick=()=>{
   const box=sheet('تفاعل');
   button(box,state.liked?'أعجبك هذا البث':'إعجاب',()=>api({action:'like'}).then(refresh));
   button(box,'رمز تعبيري',()=>{$('sheet').close();$('emojiBtn').click()});
 };
 const lowMotion=matchMedia('(prefers-reduced-motion:reduce)').matches||navigator.deviceMemory<=2||navigator.hardwareConcurrency<=2;
 $('stage').classList.toggle('quiet-motion',lowMotion);
 const meter=setInterval(()=>{
   if(closed||leaving){clearInterval(meter);return}
   if(!room||document.hidden)return;
   for(const seat of $('audioStage').querySelectorAll('[data-identity]')){
     const id=seat.dataset.identity;
     const p=room.localParticipant.identity===id?room.localParticipant:room.remoteParticipants.get(id);
     const level=p?.isSpeaking?Math.min(1,Math.max(0,p.audioLevel||0)):0;
     seat.style.setProperty('--voice-strength',level.toFixed(2));
     seat.classList.toggle('voice-active',level>0);
   }
 },lowMotion?400:140);
}
if($('bigGiftBtn')){if(!config.gifts)$('bigGiftBtn').hidden=true;$('bigGiftBtn').onclick=()=>{if(config.gifts)giftSheet();};}
if($('emojiBtn'))$('emojiBtn').onclick=()=>{
 const box=sheet('الرموز التعبيرية');
 for(const emoji of ['😀','😂','🥰','😍','👏','❤️','🌹','🔥','🎉','💙','👍','✨']){
  button(box,emoji,()=>{const input=$('text');if(!input)return;input.value=(input.value+emoji).slice(0,300);$('sheet').close();input.focus()});
 }
};
layout();updateQuickMic();window.relaxiaStageLoaded=true;
// These seats use room metadata; they are placeholders, not fabricated online users.
if(config.mode==='audio')drawAudioSeats({
 max_speakers:config.maxSpeakers || 9,
 speakers:[{identity:'host-'+config.ownerId,name:config.ownerName,owner:true,avatar_url:config.ownerAvatar||''}]
});
// Load seats, audience and chat before LiveKit connects, including recovery states.
if(!polling){polling=true;poll()}
window.addEventListener('pagehide',()=>{roomMusic?.stop();leaving=true;releasePrepared();room?.disconnect()});connect().catch(e=>{message(e);if(e.name!=='MediaFailure')reconnect()});

// Android background privacy: release camera only when the app really stops,
// not when the user taps microphone controls. Restore and reattach on resume.
let nativeCameraWasOn=false,nativeBackgroundTransition=Promise.resolve();
window.setNativeBackground=hidden=>{roomMusicBackground=!!hidden;if(hidden)roomMusic?.suspend();else{updateRoomMusic();roomMusic?.refresh();}
 nativeBackgroundTransition=nativeBackgroundTransition.catch(()=>{}).then(async()=>{
  const local=room?.localParticipant;
  if(!local||config.mode==='audio'||!speaking)return;
  if(hidden){
   if(cameraOff||nativeCameraWasOn)return;
   nativeCameraWasOn=!!local.isCameraEnabled;
   if(nativeCameraWasOn)await local.setCameraEnabled(false);
  }else if(nativeCameraWasOn){
   if(cameraOff){nativeCameraWasOn=false;return;}
   await local.setCameraEnabled(true);
   nativeCameraWasOn=false;
   // LiveKit may replace the video track on Android after backgrounding.
   const track=local.getTrackPublication(Track.Source.Camera)?.track;
   if(track&&!closed&&!leaving)renderTrack(track,local,true);
  }
 }).catch(error=>{message(error)});
 return nativeBackgroundTransition;
};

if(config.mode==='audio'){
 const follow=$('follow');
 follow.hidden=false;
 function syncHeader(){
   follow.textContent=config.owner?'المتابعون':state.following?'تتابعه':'متابعة +';
   follow.setAttribute('aria-label',config.owner?'عرض متابعي حسابك':follow.textContent);
 }
 syncHeader();
 follow.onclick=async()=>{
   if(follow.disabled)return;
   follow.disabled=true;
   try{
     if(config.owner){
       const box=sheet('المتابعون');
       async function loadPage(after){
         const page=await api({action:'host_followers',after});
         for(const name of page.names)note(box,name);
         if(!after&&!page.names.length)note(box,'لا يوجد متابعون بعد.');
         if(page.next) {
           const more=button(box,'عرض المزيد',async()=>{await loadPage(page.next);more.remove()});
         }
       }
       await loadPage(0);
     }else{
       await requestRoomFollow(config.ownerId,!state.following);
     }
   }catch(e){message(e)}finally{follow.disabled=false;syncHeader()}
 };
}
