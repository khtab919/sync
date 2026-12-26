/* Two synthetic browser devices on the existing ephemeral SFU CI. No real users
 * or provider credentials. Exercise actual private-call template, not a stub. */
const {chromium}=require('playwright'),fs=require('fs'),assert=require('node:assert/strict'),crypto=require('node:crypto');
const fixture=JSON.parse(fs.readFileSync(process.env.LIVE_SMOKE_CONFIG,'utf8'));
const base='http://127.0.0.1:8880';
async function roomExists(id){
 const b=x=>Buffer.from(JSON.stringify(x)).toString('base64url');
 const now=Math.floor(Date.now()/1000),body=b({alg:'HS256',typ:'JWT'})+'.'+b({iss:'smoke-key',iat:now,exp:now+30,video:{roomList:true}});
 const token=body+'.'+crypto.createHmac('sha256','smoke-secret-at-least-thirty-two-characters').update(body).digest('base64url');
 const r=await fetch('http://127.0.0.1:7880/twirp/livekit.RoomService/ListRooms',{method:'POST',headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:JSON.stringify({names:['private-call-'+id]})});
 assert.equal(r.status,200,'isolated provider room-list');const data=await r.json();return (data.rooms||[]).some(room=>room.name==='private-call-'+id);
}
(async()=>{
 const browser=await chromium.launch({headless:true,args:['--no-sandbox','--disable-dev-shm-usage','--use-fake-device-for-media-stream','--use-fake-ui-for-media-stream','--autoplay-policy=no-user-gesture-required']});
 const contexts=await Promise.all([0,1,2].map(()=>browser.newContext({permissions:['microphone','camera'],viewport:{width:360,height:820}})));
 let call;
 async function api(i,path,data){
  const r=await contexts[i].request[data===undefined?'get':'post'](base+path,{data,headers:{Authorization:'Bearer '+fixture.tokens[i]}});return {status:r.status(),value:await r.json()};
 }
 async function open(i,id){
  const ticket=await api(i,'/api/calls/'+id+'/ticket',{});assert.equal(ticket.status,200);
  const page=await contexts[i].newPage();page.on('pageerror',e=>console.error('private-call-pageerror',e.name));
  await page.addInitScript(()=>{window.qaCaptureCalls=0;const orig=navigator.mediaDevices?.getUserMedia?.bind(navigator.mediaDevices);if(orig)navigator.mediaDevices.getUserMedia=(...a)=>{window.qaCaptureCalls++;return orig(...a)}});
  await page.goto(base+'/health/');
  await page.evaluate(({url,ticket})=>{const form=document.createElement('form');form.method='POST';form.action=url;const input=document.createElement('input');input.name='ticket';input.value=ticket;form.append(input);document.body.append(form);form.submit()},{url:ticket.value.url,ticket:ticket.value.ticket});
  await page.waitForURL('**/room');await page.waitForFunction(()=>typeof callRoom!=='undefined');
  assert.equal(await page.evaluate(()=>config.transport),'livekit');return page;
 }
 async function actualRtp(page,video){
  await page.waitForFunction(async video=>{
   if(!callRoom||callRoom.state!=='connected'||!mediaReady)return false;
   const p=callRoom.remoteParticipants.get(expectedPeer);if(!p)return false;
   for(const source of [Track.Source.Microphone,...(video?[Track.Source.Camera]:[])]){
    const t=p.getTrackPublication(source)?.track;if(!t||t.mediaStreamTrack.readyState!=='live')return false;
    const stats=await t.getRTCStatsReport();if(!stats||![...stats.values()].some(x=>x.type==='inbound-rtp'&&x.bytesReceived>0&&x.packetsReceived>0))return false;
   }
   return true;
  },video,{timeout:40000})
 }
 try{
  for(const mode of ['audio','video']){
   const created=await api(0,'/api/calls',{peer_id:fixture.ids[1],mode});assert.equal(created.status,201);call=created.value;
   const caller=await open(0,call.id);
   await caller.waitForTimeout(1200);
   assert.equal(await caller.evaluate(()=>qaCaptureCalls),0,'ringing caller never captures');
   assert.equal(await caller.evaluate(()=>callRoom===null),true,'ringing never creates media connection');
   assert.equal(await roomExists(call.id),false,'no provider room before accept');
   assert.equal((await api(2,'/api/calls/'+call.id+'/ticket',{})).status,404,'third account cannot obtain ticket');
   assert.equal((await api(1,'/api/calls/'+call.id,{action:'accept'})).status,200);
   const callee=await open(1,call.id);
   for(const page of [caller,callee])await actualRtp(page,mode==='video');
   assert.equal(await roomExists(call.id),true);
   for(const page of [caller,callee]){
    assert.equal(await page.evaluate(()=>callRoom.remoteParticipants.size),1);
    assert.equal(await page.evaluate(()=>callRoom.localParticipant.videoTrackPublications.size),mode==='video'?1:0);
    assert.ok(await page.evaluate(()=>!!started));
   }
   // Gateway also rejects the same previously-issued access token after end.
   const access=await caller.evaluate(()=>api('POST',{kind:'media_token',data:{}}));
   const gateway=()=>contexts[0].request.get(base+'/api/live/authorize',{headers:{'X-Forwarded-Uri':'/rtc?access_token='+access.token}});
   assert.equal((await gateway()).status(),204);
   await caller.locator('#mute').click();
   await caller.waitForFunction(()=>muted&&callRoom.localParticipant.getTrackPublication(Track.Source.Microphone)?.isMuted===true,null,{timeout:10000});
   await caller.locator('#mute').click();await actualRtp(callee,mode==='video');
   if(mode==='video'){
    await caller.locator('#camera').click();
    await caller.waitForFunction(()=>cameraOff&&(!callRoom.localParticipant.getTrackPublication(Track.Source.Camera)?.track||callRoom.localParticipant.getTrackPublication(Track.Source.Camera).isMuted),null,{timeout:10000});
    await caller.locator('#camera').click();await actualRtp(callee,true);
    await caller.evaluate(()=>window.setNativeBackground(true));
    await caller.waitForFunction(()=>!callRoom.localParticipant.getTrackPublication(Track.Source.Camera)?.track||callRoom.localParticipant.getTrackPublication(Track.Source.Camera).isMuted,null,{timeout:10000});
    assert.ok(await caller.evaluate(()=>callRoom.localParticipant.getTrackPublication(Track.Source.Microphone)?.track?.mediaStreamTrack.readyState==='live'));
    await caller.evaluate(()=>window.setNativeBackground(false));await actualRtp(callee,true);
   }
   // Actual SDK/network recovery while accepted, not a cosmetic status label.
   await caller.evaluate(()=>callRoom.disconnect());
   await actualRtp(caller,mode==='video');await actualRtp(callee,mode==='video');
   for(const page of [caller,callee])await page.evaluate(()=>{window.qaCaptured=[...callRoom.localParticipant.trackPublications.values()].map(p=>p.track?.mediaStreamTrack).filter(Boolean)});
   await caller.locator('#hangup').click();
   for(const page of [caller,callee])await page.waitForFunction(()=>stopped&&callRoom===null&&qaCaptured.every(t=>t.readyState==='ended'),null,{timeout:15000});
   assert.equal((await gateway()).status(),403);assert.equal(await roomExists(call.id),false,'provider room removed');
   assert.equal((await api(0,'/api/calls/'+call.id)).value.status,'ended');
   console.log('PASS private SFU '+mode+': ringing no capture, accepted pair only, actual bidirectional RTP, mute/camera/background, real reconnect, hangup stops both and deletes room');
   await caller.close();await callee.close();call=null;
  }
 }finally{if(call)await api(0,'/api/calls/'+call.id,{action:'end'}).catch(()=>{});await browser.close()}
})().catch(e=>{console.error(e.stack);process.exitCode=1});
