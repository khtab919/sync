/* Actual synthetic SFU ONLY, called by live_smoke.cjs on disposable Actions runner.
   No production room, no customer media; Linux tc/netem targets the fixture UDP port range.
   CDP HTTP throttling does not constrain WebRTC UDP. */
const {execFileSync}=require('node:child_process');
const assert=require('node:assert/strict');
const pause=ms=>new Promise(r=>setTimeout(r,ms));
function tc(...args){
 return execFileSync('sudo',['-n','tc',...args],{encoding:'utf8',timeout:10000});
}
async function waitFor(fn,label,timeout=30000){
 const end=Date.now()+timeout;
 while(Date.now()<end){const v=await fn();if(v)return v;await pause(500)}
 throw Error(label);
}
async function receiver(page){
 return page.evaluate(async()=>{
  let videoBytes=0,audioBytes=0,frames=0,width=0,height=0,udp=false,remotePort=0;
  for(const peer of room.remoteParticipants.values())for(const pub of peer.trackPublications.values()){
   if(!pub.track||!['video','audio'].includes(pub.track.kind))continue;
   const report=await pub.track.getRTCStatsReport();if(!report)continue;
   for(const row of report.values()){
    if(row.type==='inbound-rtp'&&pub.track.kind==='video'){videoBytes+=row.bytesReceived||0;frames+=row.framesDecoded||0;width=Math.max(width,row.frameWidth||0);height=Math.max(height,row.frameHeight||0);}
    if(row.type==='inbound-rtp'&&pub.track.kind==='audio')audioBytes+=row.bytesReceived||0;
    if(row.type==='transport'&&row.selectedCandidatePairId){
     const pair=report.get(row.selectedCandidatePairId),remote=report.get(pair?.remoteCandidateId);
     if(remote?.protocol==='udp'&&remote.port>=50000&&remote.port<=50100){udp=true;remotePort=remote.port}
    }
    if(row.type==='candidate-pair'&&row.nominated&&row.state==='succeeded'){
     const remote=report.get(row.remoteCandidateId);
     if(remote?.protocol==='udp'&&remote.port>=50000&&remote.port<=50100){udp=true;remotePort=remote.port}
    }
   }
  }
  return {videoBytes,audioBytes,frames,width,height,udp,remotePort,connected:room.state==='connected'};
 });
}
async function sender(page){
 return page.evaluate(()=>{
  const camera=room.localParticipant.getTrackPublication(Track.Source.Camera);
  const mic=room.localParticipant.getTrackPublication(Track.Source.Microphone);
  const track=camera?.track,settings=track?.mediaStreamTrack?.getSettings();
  return {cameraId:track?.mediaStreamTrack?.id,micSid:mic?.trackSid,muted:camera?.isMuted,
   facing,enabled:room.localParticipant.isCameraEnabled,settings,
   encodings:(track?.sender?.getParameters()?.encodings||[]).map(e=>({rid:e.rid,maxBitrate:e.maxBitrate}))};
 });
}
async function ready(guest){
 return waitFor(async()=>{const r=await receiver(guest);return r.connected&&r.videoBytes>1000&&r.audioBytes>1000&&r.frames>5&&r.udp?r:null},'No decoded video, audio and selected fixture UDP candidate');
}
async function progress(guest,label,ms=4000){
 const prior=await receiver(guest);await pause(ms);const after=await receiver(guest);
 assert(after.connected&&after.udp,label+' transport disconnected or changed away from fixture UDP');
 assert(after.videoBytes>prior.videoBytes&&after.audioBytes>prior.audioBytes&&after.frames>prior.frames,label+' audio/video/frames stopped');
 return {video:after.videoBytes-prior.videoBytes,audio:after.audioBytes-prior.audioBytes,frames:after.frames-prior.frames,width:after.width,height:after.height};
}
async function runQualityNetwork(host,guest){
 const initial=await ready(guest),old=await sender(host);
 assert(old.cameraId&&old.micSid&&old.enabled,'Camera and microphone baseline missing');
 // Existing UI handler, fake camera device restart; not proof of physical lens hardware.
 await host.evaluate(()=>document.getElementById('switch').click());
 const switched=await waitFor(async()=>{const p=await sender(host);return p.cameraId&&p.cameraId!==old.cameraId&&p.facing!==old.facing&&p.micSid===old.micSid?p:null},'Camera switch did not replace actual media track while preserving microphone SID');
 await progress(guest,'camera switch');
 // Simulate Native WebView background hook; while hidden switch must not start new capture.
 await host.evaluate(()=>window.setNativeBackground(true));
 const background=await sender(host);assert(!background.enabled&&background.micSid===old.micSid,'Background did not disable camera or affected mic');
 await host.evaluate(()=>document.getElementById('switch').click());await pause(600);
 const blocked=await sender(host);assert(!blocked.enabled&&blocked.facing===background.facing&&blocked.micSid===old.micSid,'Background switch unexpectedly changed camera');
 await host.evaluate(()=>window.setNativeBackground(false));
 await waitFor(async()=>{const p=await sender(host);return p.enabled&&p.micSid===old.micSid?p:null},'Camera did not recover or mic changed after foreground');
 await progress(guest,'foreground camera');
 const normal=await progress(guest,'unshaped baseline',5000);
 let installed=false,shaped=[],counters;
 try{
  // All unclassified local traffic goes to unchanged band 1. Only fixture UDP
  // source/destination 50000..50100 goes through the netem queue.
  tc('qdisc','add','dev','lo','root','handle','1:','prio','bands','3','priomap',...Array(16).fill('0'));installed=true;
  tc('qdisc','add','dev','lo','parent','1:3','handle','30:','netem','limit','120','delay','45ms','5ms','loss','3%','rate','1100kbit');
  tc('filter','add','dev','lo','protocol','ip','parent','1:','prio','10','flower','ip_proto','udp','src_port','50000-50100','flowid','1:3');
  tc('filter','add','dev','lo','protocol','ip','parent','1:','prio','11','flower','ip_proto','udp','dst_port','50000-50100','flowid','1:3');
  await pause(5000);
  for(let i=0;i<5;i++)shaped.push(await progress(guest,'shaped window '+i,3000));
  const output=tc('-s','qdisc','show','dev','lo');
  const netem=output.match(/qdisc netem 30:[^\n]*\n\s+Sent (\d+) bytes (\d+) pkt \(dropped (\d+)/);
  assert(netem&&Number(netem[1])>0&&Number(netem[3])>0,'Shaping counters do not prove actual packets and loss: '+output);
  counters={bytes:Number(netem[1]),packets:Number(netem[2]),drops:Number(netem[3])};
  const received=shaped.reduce((sum,p)=>sum+p.video+p.audio,0)*8/15;
  assert(received<1250000,'Receiver exceeded shaped nominal bitrate bound');
  assert((await sender(host)).micSid===old.micSid,'Mic publication replaced under video shaping');
 }finally{if(installed)tc('qdisc','del','dev','lo','root','handle','1:')}
 const recovery=await progress(guest,'post-shaping recovery',5000);
 console.log(JSON.stringify({controlledNetwork:true,baseline:{...normal,remotePort:initial.remotePort},constrained:shaped,netem:counters,configuredAggregateKbps:1100,configuredLossPercent:3,cameraRestart:true,backgroundSwitchBlocked:true,sameMicSid:true,recovery}));
}
async function verifyLowProfile(host,guest){
 const p=await sender(host),r=await ready(guest),d=await progress(guest,'low-data real RTP',5000);
 assert(p.settings&&Math.min(p.settings.width,p.settings.height)<=360,'Low-data capture unexpectedly exceeded 360p');
 assert(p.encodings.length===2&&p.encodings.every(e=>e.rid&&Number.isFinite(e.maxBitrate))&&p.encodings.reduce((sum,e)=>sum+e.maxBitrate,0)<=640000,'Low-data sender encodings exceeded two-layer cap');
 assert(p.micSid,'Low-data mic missing');
 console.log(JSON.stringify({actualLowProfile:true,source:p.settings.width+'x'+p.settings.height,layers:p.encodings.length,nominalBitrate:p.encodings.reduce((sum,e)=>sum+e.maxBitrate,0),decoded:r.width+'x'+r.height,received:d}));
}
module.exports={runQualityNetwork,verifyLowProfile};
