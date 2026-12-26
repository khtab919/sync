/* Real LiveKit, two synthetic accounts on the existing isolated localhost SFU.
 * A generated NON-MUSICAL single tone, no external media or recording. */
const {chromium}=require('playwright'), fs=require('fs'), assert=require('node:assert/strict');
const fixture=JSON.parse(fs.readFileSync(process.env.LIVE_SMOKE_CONFIG,'utf8'));
const base='http://127.0.0.1:8880', sleep=ms=>new Promise(r=>setTimeout(r,ms));
function tone(){
 const rate=16000,n=rate*120,b=Buffer.alloc(44+n*2);
 b.write('RIFF',0);b.writeUInt32LE(b.length-8,4);b.write('WAVEfmt ',8);b.writeUInt32LE(16,16);
 b.writeUInt16LE(1,20);b.writeUInt16LE(1,22);b.writeUInt32LE(rate,24);b.writeUInt32LE(rate*2,28);
 b.writeUInt16LE(2,32);b.writeUInt16LE(16,34);b.write('data',36);b.writeUInt32LE(n*2,40);
 for(let i=0;i<n;i++)b.writeInt16LE(Math.round(8000*Math.sin(2*Math.PI*440*i/rate)),44+i*2);
 return b;
}
(async()=>{
 const browser=await chromium.launch({headless:true,args:['--no-sandbox','--disable-dev-shm-usage','--use-fake-device-for-media-stream','--use-fake-ui-for-media-stream','--autoplay-policy=no-user-gesture-required']});
 const contexts=await Promise.all([0,1].map(()=>browser.newContext({permissions:['microphone','camera'],viewport:{width:320,height:640}})));
 let row;
 async function api(i,path,data){
  const r=await contexts[i].request[data===undefined?'get':'post'](base+path,{data,headers:{Authorization:'Bearer '+fixture.tokens[i]}});
  return {status:r.status(),value:await r.json()};
 }
 async function open(i){
  const admission=await api(i,'/api/live/'+row.id+'/admission',{confirmed:true,price_cents:row.price_cents});
  assert.equal(admission.status,200);assert.equal(admission.value.room_audio_enabled,i===0&&!row.private);
  const page=await contexts[i].newPage();
  page.on('pageerror',e=>process.stderr.write('audio-pageerror: '+e.name+'\n'));
  await page.goto(base+'/health/');
  await page.evaluate(({url,ticket})=>{const f=document.createElement('form');f.method='POST';f.action=url;const x=document.createElement('input');x.name='ticket';x.value=ticket;f.append(x);document.body.append(f);f.submit()},admission.value);
  await page.waitForURL('**/room');
  await page.waitForFunction(()=>typeof room!=='undefined'&&room?.state==='connected',null,{timeout:40000});
  // This emulates only the Android picker capability in synthetic browser QA.
  await page.evaluate(()=>{window.syntheticCapability=true;window.LayaliLive={canPickRoomAudio:()=>window.syntheticCapability,roomMicStatus:()=>{}};updateRoomMusic()});
  return page;
 }
 const mic=p=>p.evaluate(()=>{const x=room.localParticipant.getTrackPublication(Track.Source.Microphone);return {sid:x?.trackSid||'',muted:!!x?.isMuted}});
 async function play(host){
  await host.locator('#roomMusic').click();
  const check=host.getByRole('checkbox',{name:'أؤكد أن لدي حق بث الملف المختار'});if(!await check.isChecked())await check.check();
  await host.locator('#sheetBody input[type=file]').setInputFiles({name:'synthetic-tone.wav',mimeType:'audio/wav',buffer:tone()});
  assert.equal(await host.evaluate(()=>!!room.localParticipant.getTrackPublication(Track.Source.ScreenShareAudio)),false,'selection must not publish');
  await host.getByRole('button',{name:'تشغيل',exact:true}).click();
  await host.waitForFunction(()=>!!room.localParticipant.getTrackPublication(Track.Source.ScreenShareAudio),null,{timeout:20000});
 }
 async function hostMusic(host){return host.evaluate(()=>{const p=room.localParticipant.getTrackPublication(Track.Source.ScreenShareAudio);return {sid:p?.trackSid||'',ready:p?.track?.mediaStreamTrack?.readyState||null}})}
 async function remote(host,guest,audible=true,expectedSid=null,phase='initial'){
  // Every phase observes the current remote publication. Rebind the analyser
  // only if LiveKit changes the receiver track; the host's publication SID must
  // remain the same for gain changes and pause/resume.
  try{
   const before=await hostMusic(host);assert.ok(before.sid&&before.ready==='live','host music publication absent at '+phase);
   const sid=expectedSid||before.sid;assert.equal(before.sid,sid,'host must not republish music at '+phase);
   await guest.waitForFunction(async({sid,audible})=>{
    for(const p of room.remoteParticipants.values()){
     const pub=p.getTrackPublication(Track.Source.ScreenShareAudio),t=pub?.track;
     if(pub?.trackSid!==sid||!t||t.mediaStreamTrack?.readyState!=='live')continue;
     const stats=await t.getRTCStatsReport();
     if(!stats||![...stats.values()].some(v=>v.type==='inbound-rtp'&&v.bytesReceived>0))continue;
     const current=p.getTrackPublication(Track.Source.ScreenShareAudio);
     if(current?.track!==t||current.trackSid!==sid||t.mediaStreamTrack.readyState!=='live')continue;
     if(window.syntheticAnalyserTrack!==t.mediaStreamTrack){
      if(window.syntheticAnalyserContext)await window.syntheticAnalyserContext.close().catch(()=>{});
      if(p.getTrackPublication(Track.Source.ScreenShareAudio)?.track!==t||t.mediaStreamTrack.readyState!=='live')continue;
      const ctx=new AudioContext(),a=ctx.createAnalyser(),silent=ctx.createGain();silent.gain.value=0;
      ctx.createMediaStreamSource(new MediaStream([t.mediaStreamTrack])).connect(a);a.connect(silent);silent.connect(ctx.destination);
      window.syntheticAnalyserContext=ctx;window.syntheticAnalyserTrack=t.mediaStreamTrack;await ctx.resume();
      window.syntheticRms=()=>{if(t.mediaStreamTrack.readyState!=='live')return -1;const x=new Float32Array(a.fftSize);a.getFloatTimeDomainData(x);return Math.sqrt(x.reduce((sum,v)=>sum+v*v,0)/x.length)};
     }
     if(p.getTrackPublication(Track.Source.ScreenShareAudio)?.track!==t||t.mediaStreamTrack.readyState!=='live')continue;
     const rms=window.syntheticRms();if(audible?rms>.01:rms>=0&&rms<.004)return true;
    }
    return false;
   },{sid,audible},{timeout:phase==='initial'?45000:15000,polling:200});
   assert.deepEqual(await hostMusic(host),{sid,ready:'live'},'same host music publication after '+phase);
   return sid;
  }catch(error){
   for(const [kind,page] of [['host',host],['guest',guest]]){
    const diagnostic=await page.evaluate(()=>({connection:room?.state,status:state?.status,canPublish:state?.can_publish,sources:state?.publish_sources,
      local:[...(room?.localParticipant?.trackPublications?.values()||[])].map(p=>({source:p.source,sid:p.trackSid,muted:!!p.isMuted,ready:p.track?.mediaStreamTrack?.readyState||null})),
      remote:[...(room?.remoteParticipants?.values()||[])].flatMap(p=>[...p.trackPublications.values()].map(t=>({source:t.source,sid:t.trackSid,muted:!!t.isMuted,ready:t.track?.mediaStreamTrack?.readyState||null}))),
      audioStatus:document.querySelector('#sheetBody [role=status]')?.textContent||'',slider:document.querySelector('#sheetBody input[type=range]')?.value||null,
      analyserContext:window.syntheticAnalyserContext?.state||null,rms:window.syntheticRms?.()??null})).catch(()=>({unavailable:true}));
    console.error('room audio synthetic diagnostic',phase,kind,JSON.stringify(diagnostic));
   }
   throw error;
  }
 }
 try{
  const created=await api(0,'/api/live',{title:'Synthetic public room audio source QA',mode:'audio',private:false,price_cents:0,max_viewers:2,minimum_seconds:30,max_speakers:5});
  assert.equal(created.status,201);row=created.value;
  const host=await open(0);
  await host.waitForFunction(()=>speaking&&mediaReady&&room.localParticipant.getTrackPublication(Track.Source.Microphone),null,{timeout:20000});
  for(let i=0;i<25;i++){if((await api(0,'/api/live/'+row.id)).value.status==='active')break;await sleep(500)}
  assert.equal((await api(0,'/api/live/'+row.id)).value.status,'active');
  await host.waitForFunction(()=>!document.getElementById('roomMusic').hidden,null,{timeout:15000});
  const geom=await host.evaluate(()=>{const a=[...document.querySelectorAll('.quick-actions>button')].filter(x=>!x.hidden&&getComputedStyle(x).display!=='none');return{rows:new Set(a.map(x=>Math.round(x.getBoundingClientRect().top))).size,overflow:document.documentElement.scrollWidth>innerWidth}});
  assert.equal(geom.rows,1);assert.equal(geom.overflow,false);
  await host.locator('#micQuick').click();
  await host.waitForFunction(()=>room.localParticipant.getTrackPublication(Track.Source.Microphone)?.isMuted,null,{timeout:10000});
  const originalMic=await mic(host);
  // Test-only graph tap: inspect actual decoded host monitor while the
  // existing guest sampler independently verifies real SFU RTP and audio.
  await host.evaluate(()=>{
   const createInput=AudioContext.prototype.createMediaElementSource,createGain=AudioContext.prototype.createGain;
   AudioContext.prototype.createMediaElementSource=function(...args){this.syntheticRoomAudio=true;return createInput.apply(this,args)};
   AudioContext.prototype.createGain=function(...args){
    const gain=createGain.apply(this,args),ctx=this,connect=gain.connect;
    gain.connect=function(dest,...rest){
     if(ctx.syntheticRoomAudio&&dest===ctx.destination){
      const a=ctx.createAnalyser(),silent=createGain.call(ctx);silent.gain.value=0;
      connect.call(gain,a);a.connect(silent);silent.connect(ctx.destination);
      window.syntheticMonitor={ctx,gain,rms:()=>{const x=new Float32Array(a.fftSize);a.getFloatTimeDomainData(x);return Math.sqrt(x.reduce((sum,v)=>sum+v*v,0)/x.length)}};
     }
     return connect.call(gain,dest,...rest);
    };return gain;
   };
  });
  const monitorRms=audible=>host.waitForFunction(audible=>{const m=window.syntheticMonitor;return m?.ctx.state==='running'&&(audible?m.rms()>.01:m.rms()<.004)},audible,{timeout:15000,polling:100});
  const guest=await open(1);
  assert.equal(await guest.locator('#roomMusic').count(),0);
  assert.equal(await guest.evaluate(()=>state.publish_sources?.includes('screen_share_audio')||false),false);
  assert.equal((await api(1,'/api/live/'+row.id)).value.payment_status,'free');
  await play(host);const musicSid=await remote(host,guest);assert.deepEqual(await mic(host),originalMic);
  assert.equal(await host.getByRole('checkbox',{name:'استمع على هاتفي'}).isChecked(),true);
  await monitorRms(true);
  await host.getByRole('checkbox',{name:'استمع على هاتفي'}).uncheck();await monitorRms(false);
  await remote(host,guest,true,musicSid,'host-monitor-muted');
  await host.getByRole('checkbox',{name:'استمع على هاتفي'}).check();await monitorRms(true);
  await remote(host,guest,true,musicSid,'host-monitor-unmuted');
  assert.deepEqual(await mic(host),originalMic);
  console.log('PASS distinct actual LiveKit inbound RTP + decoded host monitor and guest tone; host-only');
  await guest.locator('#more').click();
  try{await guest.getByRole('button',{name:'كتم الموسيقى فقط',exact:true}).click({timeout:10000})}catch(e){
   console.error('music-only menu diagnostics',JSON.stringify({guest:await guest.evaluate(()=>({room:room.state,music:[...room.remoteParticipants.values()].map(p=>{const pub=p.getTrackPublication(Track.Source.ScreenShareAudio);return pub?{source:pub.source,sid:pub.trackSid,subscribed:pub.isSubscribed,ready:pub.track?.mediaStreamTrack?.readyState}:null}),audio:[...document.querySelectorAll('audio[data-live-remote]')].map(a=>({music:a.dataset.roomMusic||null,muted:a.muted}))})),host:await host.evaluate(()=>{const p=room.localParticipant.getTrackPublication(Track.Source.ScreenShareAudio);return {room:room.state,source:p?.source,sid:p?.trackSid,ready:p?.track?.mediaStreamTrack?.readyState,grant:state.publish_sources?.includes('screen_share_audio'),allowed:roomMusic?.allowed()}})}));throw e;
  }
  assert.equal(await guest.evaluate(()=>document.querySelectorAll('audio[data-room-music]').length>0&&[...document.querySelectorAll('audio[data-room-music]')].every(x=>x.muted)),true);
  assert.equal(await guest.evaluate(()=>speakerMuted),false);
  await guest.getByRole('button',{name:'تشغيل الموسيقى',exact:true}).click();await guest.evaluate(()=>$('sheet').close());
  await host.getByRole('slider',{name:'مستوى الموسيقى',exact:true}).evaluate(el=>{el.value='0';el.dispatchEvent(new Event('input'))});
  await remote(host,guest,false,musicSid,'gain-zero');
  await monitorRms(true);
  await host.getByRole('slider',{name:'مستوى الموسيقى',exact:true}).evaluate(el=>{el.value='80';el.dispatchEvent(new Event('input'))});
  await remote(host,guest,true,musicSid,'gain-restored');
  await host.getByRole('button',{name:'إيقاف مؤقت',exact:true}).click();
  await remote(host,guest,false,musicSid,'pause');await monitorRms(false);
  await host.getByRole('button',{name:'استئناف',exact:true}).click();
  await remote(host,guest,true,musicSid,'resume');await monitorRms(true);
  await sleep(33000);assert.equal((await api(1,'/api/live/'+row.id)).value.payment_status,'free');
  console.log('PASS free public music-only actual RTP for more than 30 seconds without paid entry');
  await host.getByRole('button',{name:'إيقاف',exact:true}).click();
  await host.waitForFunction(()=>!room.localParticipant.getTrackPublication(Track.Source.ScreenShareAudio),null,{timeout:10000});
  await host.waitForFunction(()=>window.syntheticMonitor?.ctx.state==='closed');
  assert.deepEqual(await mic(host),originalMic);
  await host.evaluate(()=>$('sheet').close());await host.locator('#micQuick').click();
  await host.waitForFunction(()=>!room.localParticipant.getTrackPublication(Track.Source.Microphone)?.isMuted,null,{timeout:10000});
  const liveMic=await mic(host);assert.equal(liveMic.sid,originalMic.sid);
  await play(host);await remote(host,guest);
  // Simulated native capability revocation; authoritative backend source
  // revocation is independently verified by AudioGrantWatchTests.
  await host.evaluate(()=>{window.syntheticCapability=false;updateRoomMusic()});
  await host.waitForFunction(()=>!room.localParticipant.getTrackPublication(Track.Source.ScreenShareAudio),null,{timeout:10000});
  assert.deepEqual(await mic(host),liveMic);assert.equal(await host.evaluate(()=>room.state),'connected');
  await guest.waitForFunction(async()=>{for(const p of room.remoteParticipants.values()){const t=p.getTrackPublication(Track.Source.Microphone)?.track;if(t&&[...(await t.getRTCStatsReport()).values()].some(s=>s.type==='inbound-rtp'&&s.bytesReceived>0))return true;}return false},null,{timeout:10000});
  console.log('PASS per-listener mute + gain/pause/resume/stop/revoke without changing microphone SID or connection');
  // The production candidate intentionally denies audio sharing in paid rooms.
  // End the free room, then verify the actual paid SFU grant rejects direct SDK
  // publication by even the authenticated owner. No real users or money.
  await api(0,'/api/live/'+row.id,{action:'end'});await host.close();await guest.close();
  const paid=await api(0,'/api/live',{title:'Synthetic paid music denial',mode:'audio',private:true,price_cents:100,max_viewers:2,minimum_seconds:30,max_speakers:5});
  assert.equal(paid.status,201);row=paid.value;
  const paidHost=await open(0);
  await paidHost.waitForFunction(()=>speaking&&mediaReady&&room.localParticipant.getTrackPublication(Track.Source.Microphone),null,{timeout:20000});
  assert.equal(await paidHost.locator('#roomMusic').count(),0);
  await paidHost.waitForFunction(()=>Array.isArray(state.publish_sources)&&state.publish_sources.includes('microphone'),null,{timeout:15000});
  assert.equal(await paidHost.evaluate(()=>state.publish_sources.includes('screen_share_audio')),false);
  await paidHost.locator('#more').click();await paidHost.getByRole('button',{name:'موسيقى الغرفة · التحقق من الإتاحة',exact:true}).click();
  assert.ok(await paidHost.getByText('الموسيقى متاحة لصاحب الغرفة الصوتية المجانية والعامة وغير المقفلة فقط.',{exact:true}).isVisible());
  await paidHost.evaluate(()=>$('sheet').close());
  const rejected=await paidHost.evaluate(async()=>{
   const ctx=new AudioContext(),osc=ctx.createOscillator(),out=ctx.createMediaStreamDestination();
   osc.frequency.value=440;osc.connect(out);osc.start();await ctx.resume();
   const track=out.stream.getAudioTracks()[0];let accepted=false,timer;
   try{await Promise.race([room.localParticipant.publishTrack(track,{source:Track.Source.ScreenShareAudio,name:'synthetic-denied-tone'}),
      new Promise((_,reject)=>{timer=setTimeout(()=>reject(Error('timeout')),10000)})]);accepted=true}
   catch(e){if(e?.message==='timeout')throw e}
   finally{clearTimeout(timer);track.stop();try{await room.localParticipant.unpublishTrack(track,true)}catch{};osc.stop();await ctx.close()}
   return !accepted;
  });
  assert.equal(rejected,true,'actual paid owner SFU must reject music publication');
  assert.equal(await paidHost.evaluate(()=>!!room.localParticipant.getTrackPublication(Track.Source.ScreenShareAudio)),false);
  console.log('PASS actual paid room owner cannot publish music source; existing paid microphone permission preserved');

 }finally{if(row)await api(0,'/api/live/'+row.id,{action:'end'}).catch(()=>{});await browser.close()}
})().catch(e=>{console.error(e.stack);process.exitCode=1});
