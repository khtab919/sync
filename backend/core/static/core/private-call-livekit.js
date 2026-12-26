/* Private call SFU client. Existing one-use ticket and signed call controls
 * authorize the accepted pair; no camera or microphone opens while ringing. */
'use strict';
const config=JSON.parse(document.getElementById('config').textContent),$=id=>document.getElementById(id);
const {Room,RoomEvent,Track,ConnectionState}=window.LivekitClient||{};
let callRoom=null,expectedPeer='',stopped=false,joining=false,started=null,mediaReady=false,
 muted=false,cameraOff=false,facing='user',background=false,switching=false,transition=Promise.resolve(),
 failures=0,reconnectSince=0,remoteAudio=null,remoteVideo=null;
const remote=$('remote'),local=$('local'),path='/api/calls/'+config.call+'/signal';
const peerName=String(config.peerName||'');
$('initial').textContent=peerName.trim().slice(0,1);$('peerName').textContent=peerName;
document.querySelector('.top-name').textContent=peerName;$('verifiedBadge').hidden=!config.peerVerified;document.querySelector('.top-verified').hidden=!config.peerVerified;
if(config.peerAvatar&&/^https:\/\//.test(config.peerAvatar)){const img=$('avatar');img.onload=()=>img.hidden=false;img.src=config.peerAvatar;const ambient=$('ambientImg');ambient.onload=()=>ambient.hidden=false;ambient.src=config.peerAvatar}
if(config.video)document.body.classList.add('video');
remote.muted=true;local.muted=true;
function state(message,detail=''){if(!stopped){$('state').textContent=message;$('topState').textContent=message;$('substate').textContent=detail}}
async function api(method='GET',body){
 const abort=new AbortController(),timer=setTimeout(()=>abort.abort(),12000);
 try{
  const r=await fetch(path,{method,headers:{'X-Call-Token':config.token,'Content-Type':'application/json',...(config.web?{'X-CSRFToken':config.csrf}:{})},body:body?JSON.stringify(body):undefined,cache:'no-store',signal:abort.signal});
  if(!r.ok){const e=Error('control_unavailable');e.http=r.status;throw e}
  return await r.json();
 }finally{clearTimeout(timer)}
}
function clearTracks(){
 if(remoteAudio){remoteAudio.detach().forEach(el=>{if(el!==remote&&el!==local)el.remove()});remoteAudio=null}
 if(remoteVideo){remoteVideo.detach(remote);remoteVideo=null}
 local.srcObject=null;remote.srcObject=null;
}
function disconnect(){
 const room=callRoom;callRoom=null;mediaReady=false;
 if(room){room.removeAllListeners();for(const pub of room.localParticipant.trackPublications.values())pub.track?.mediaStreamTrack?.stop();room.disconnect().catch(()=>{})}
 clearTracks();
}
function finish(message){
 if(stopped)return;stopped=true;disconnect();$('state').textContent=message;$('substate').textContent='';
 $('resume').style.display='none';document.body.classList.remove('connected');document.querySelectorAll('#controls button:not(#hangup)').forEach(b=>b.disabled=true)
}
function updateControls(){
 $('mute').disabled=!mediaReady;$('mute').setAttribute('aria-pressed',String(muted));document.querySelector('#mute .label').textContent=muted?'تشغيل الميكروفون':'كتم';
 if(config.video){for(const id of ['camera','switch']){$(id).style.display='flex';$(id).disabled=!mediaReady||background}
  $('camera').setAttribute('aria-pressed',String(cameraOff));document.querySelector('#camera .label').textContent=cameraOff?'تشغيل الكاميرا':'الكاميرا';local.style.display=!cameraOff&&!background?'block':'none';
 }
}
function connected(){
 if(stopped||callRoom?.state!==ConnectionState.Connected)return;
 if(!mediaReady||!callRoom.remoteParticipants.has(expectedPeer)){state('جارٍ ربط الاتصال…');return}
 reconnectSince=0;started=started||Date.now();document.body.classList.add('connected');state('متصل');updateControls();
}
function attach(track,pub,participant){
 if(stopped||participant.identity!==expectedPeer)return;
 const source=pub?.source??track.source;
 if(source===Track.Source.Microphone&&track.kind===Track.Kind.Audio){
  if(remoteAudio===track)return;
  if(remoteAudio)remoteAudio.detach().forEach(el=>el.remove());
  remoteAudio=track;const el=track.attach();el.autoplay=true;el.playsInline=true;document.body.append(el);
  el.play().catch(()=>$('resume').style.display='block');
 }else if(config.video&&source===Track.Source.Camera&&track.kind===Track.Kind.Video){
  if(remoteVideo===track)return;
  if(remoteVideo)remoteVideo.detach(remote);
  remoteVideo=track;track.attach(remote);remote.play().catch(()=>$('resume').style.display='block');
 }
 connected();
}
function detach(track){
 if(track===remoteAudio){track.detach().forEach(el=>el.remove());remoteAudio=null}
 if(track===remoteVideo){track.detach(remote);remoteVideo=null}
}
function localVideo(){
 const tr=callRoom?.localParticipant.getTrackPublication(Track.Source.Camera)?.track;
 if(tr&&!background&&!cameraOff){tr.attach(local);local.muted=true;local.style.display='block';local.style.transform=facing==='user'?'scaleX(-1)':'none'}
 else local.style.display='none';
}
// A stalled SDK handshake must not hold the call poll forever. A late
// completion belongs only to this abandoned Room, never a replacement.
async function connectPrivateWithDeadline(client,url,token,timeoutMs=18000){
 let timer,expired=false;
 const pending=Promise.resolve().then(()=>client.connect(url,token));
 pending.then(()=>{
  if(expired)Promise.resolve().then(()=>client.disconnect()).catch(()=>{});
 },()=>{});
 try{
  return await Promise.race([pending,new Promise((_,reject)=>{
   timer=setTimeout(()=>{expired=true;reject(Error('signaling_timeout'))},timeoutMs);
  })]);
 }finally{clearTimeout(timer)}
}
async function join(){
 if(stopped||joining||callRoom?.state===ConnectionState.Connected)return;
 joining=true;let room;
 try{
  if(!Room||!navigator.mediaDevices)throw Error('unsupported');
  const grant=await api('POST',{kind:'media_token',data:{}});
  if(stopped)return;
  if(!grant.token||!grant.url||!grant.peer)throw Error('invalid_grant');
  expectedPeer=grant.peer;room=new Room({adaptiveStream:true,dynacast:true});callRoom=room;
  room.on(RoomEvent.TrackSubscribed,attach);
  room.on(RoomEvent.TrackUnsubscribed,detach);
  room.on(RoomEvent.ParticipantConnected,()=>connected());
  room.on(RoomEvent.ParticipantDisconnected,p=>{if(p.identity===expectedPeer){state('بانتظار إعادة اتصال الطرف الآخر');reconnectSince=reconnectSince||Date.now()}});
  room.on(RoomEvent.ConnectionStateChanged,next=>{if(stopped||room!==callRoom)return;if(next===ConnectionState.Connected){connected()}else if(next===ConnectionState.Reconnecting||next===ConnectionState.Disconnected){reconnectSince=reconnectSince||Date.now();state('إعادة الاتصال…');}});
  await connectPrivateWithDeadline(room,grant.url,grant.token);
  if(stopped||room!==callRoom){await room.disconnect();return}
  await room.localParticipant.setMicrophoneEnabled(!muted,{echoCancellation:true,noiseSuppression:true});
  if(stopped||room!==callRoom){await room.disconnect();return}
  if(config.video&&!cameraOff&&!background){await room.localParticipant.setCameraEnabled(true,{facingMode:facing,resolution:{width:640,height:480,frameRate:20}});if(background||stopped)await room.localParticipant.setCameraEnabled(false)}
  if(stopped||room!==callRoom){await room.disconnect();return}
  mediaReady=true;localVideo();updateControls();
  for(const p of room.remoteParticipants.values())for(const pub of p.trackPublications.values())if(pub.isSubscribed&&pub.track)attach(pub.track,pub,p);
  connected();
 }catch(e){
  if(room===callRoom)disconnect();
  if(stopped)return;
  if(e.name==='NotAllowedError'||e.name==='PermissionDeniedError'){
   finish('اسمح باستخدام الميكروفون والكاميرا للاتصال.');api('POST',{kind:'hangup',data:{}}).catch(()=>{});
  }else{reconnectSince=reconnectSince||Date.now();state('تعذّر ربط الاتصال. إعادة المحاولة…')}
 }finally{joining=false}
}
async function poll(){
 while(!stopped){
  try{
   const result=await api();failures=0;
   if(!['ringing','accepted'].includes(result.status)){finish(result.status==='rejected'?'تم رفض الاتصال':result.status==='missed'?'لم يتم الرد':'انتهت المكالمة');break}
   if(result.status==='ringing')state(result.ringing_at?'يرن… بانتظار الرد':'جارٍ الاتصال…','بانتظار الرد');
   else if(!callRoom||callRoom.state===ConnectionState.Disconnected){if(callRoom)disconnect();await join()}else connected();
  }catch(e){if(e.http===401||e.http===403){finish('انتهت صلاحية الاتصال.');break}state('إعادة الاتصال… تحقق من الشبكة');if(++failures>=5){finish('تعذّر استعادة الاتصال. حاول مجددًا.');break}}
  if(reconnectSince&&Date.now()-reconnectSince>35000){finish('تعذّر استعادة الاتصال. حاول مجددًا.');api('POST',{kind:'hangup',data:{}}).catch(()=>{});break}
  await new Promise(r=>setTimeout(r,900))
 }
}
$('mute').onclick=async()=>{if(!mediaReady||stopped)return;const b=$('mute');b.disabled=true;try{await callRoom.localParticipant.setMicrophoneEnabled(muted);muted=!muted}catch(e){state('تعذر تغيير الميكروفون')}finally{updateControls()}};
function serial(task){transition=transition.catch(()=>{}).then(task).catch(()=>state('تعذرت استعادة الكاميرا؛ الصوت مستمر.'));return transition}
$('camera').onclick=()=>serial(async()=>{if(!mediaReady||stopped||background||!config.video)return;const next=!cameraOff;await callRoom.localParticipant.setCameraEnabled(!next,{facingMode:facing,resolution:{width:640,height:480,frameRate:20}});cameraOff=next;localVideo();updateControls()});
$('switch').onclick=()=>serial(async()=>{if(switching||stopped||background||cameraOff||!config.video||!mediaReady)return;const track=callRoom.localParticipant.getTrackPublication(Track.Source.Camera)?.track;if(!track)return;switching=true;try{const next=facing==='user'?'environment':'user';await track.restartTrack({facingMode:next,resolution:{width:640,height:480,frameRate:20}});facing=next;if(background){track.mediaStreamTrack?.stop();await callRoom.localParticipant.setCameraEnabled(false)}localVideo()}finally{switching=false}});
$('pipSwitch').onclick=()=>$('switch').click();
window.setNativeBackground=hidden=>{
 background=!!hidden;const peer=callRoom?.localParticipant;
 if(background)peer?.getTrackPublication(Track.Source.Camera)?.track?.mediaStreamTrack?.stop();
 return serial(async()=>{if(stopped||!peer||peer!==callRoom?.localParticipant||!config.video)return;
  if(background)await peer.setCameraEnabled(false);
  else if(!cameraOff&&mediaReady)await peer.setCameraEnabled(true,{facingMode:facing,resolution:{width:640,height:480,frameRate:20}});
  localVideo();updateControls();
 });
};
$('hangup').onclick=()=>window.relaxiaConfirmEnd(async()=>{finish('انتهت المكالمة');try{await api('POST',{kind:'hangup',data:{}})}catch(e){}if(window.LayaliCall)window.LayaliCall.endCall();else if(config.web)location.assign('/web/?view=calls')},stopped);
$('resume').onclick=()=>callRoom?.startAudio().then(()=>$('resume').style.display='none').catch(()=>{});
setInterval(()=>{if(started&&!stopped){const n=Math.floor((Date.now()-started)/1000),elapsed=Math.floor(n/60)+':'+String(n%60).padStart(2,'0');$('timer').textContent=elapsed;$('topTimer').textContent=elapsed}},1000);
window.addEventListener('pagehide',()=>finish('انتهت المكالمة'));window.addEventListener('beforeunload',()=>finish('انتهت المكالمة'));
if(!Room){finish('تعذّر تحميل خدمة الاتصال. حاول مجددًا.')}else poll();
