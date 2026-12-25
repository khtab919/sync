/* Local browser state fixture: mocked signaling/ICE stats, real generated local
   audio/video tracks. Not actual TURN transport. No external calls/accounts. */
const {chromium}=require('playwright'),assert=require('assert/strict'),fs=require('fs'),path=require('path'),http=require('http');
const template=fs.readFileSync(path.join(__dirname,'../core/templates/core/call_room.html'),'utf8');
function html(caller){
 const config={call:'synthetic',caller,video:true,status:caller?'ringing':'accepted',token:'test-only',iceServers:[],relayOnly:false,peerName:'Synthetic peer',peerFrame:120,peerAvatar:'',peerVerified:false};
 return template.replace('{{ theme|default:\'dark\' }}','dark').replace('{{ config|json_script:"config" }}','<script id="config" type="application/json">'+JSON.stringify(config)+'</script>').replaceAll('{{ nonce }}','fixture');
}
(async()=>{
 const server=http.createServer((req,res)=>{
  res.setHeader('Content-Type','text/html');
  res.setHeader('Content-Security-Policy',"default-src 'none'; script-src 'nonce-fixture'; style-src 'self' 'unsafe-inline'; media-src 'self' blob:; connect-src 'self'; img-src 'self' data: https:; frame-ancestors 'none'; base-uri 'none'");
  res.end(html(!req.url.includes('callee')));
 });
 await new Promise(r=>server.listen(0,'127.0.0.1',r));
 let browser;
 try{
  browser=await chromium.launch({headless:true,executablePath:process.env.CHROMIUM_PATH||undefined,args:['--no-sandbox','--disable-dev-shm-usage','--autoplay-policy=no-user-gesture-required']});
  const base='http://127.0.0.1:'+server.address().port;
  async function pageFor(caller){
   const page=await browser.newPage({viewport:{width:320,height:480}});
   await page.addInitScript(()=>{
    window.captureCount=0;window.answerCount=0;window.offerCount=0;window.testPackets=0;
    const ctx=new AudioContext();ctx.resume().catch(()=>{});
    const tone=ctx.createOscillator(),dest=ctx.createMediaStreamDestination();tone.connect(dest);tone.start();
    Object.defineProperty(navigator,'mediaDevices',{value:{getUserMedia:async c=>{
     captureCount++;const tracks=[];
     if(c.audio)tracks.push(dest.stream.getAudioTracks()[0].clone());
     if(c.video){const canvas=document.createElement('canvas');canvas.width=128;canvas.height=96;
      const context=canvas.getContext('2d');context.fillStyle='#244db3';context.fillRect(0,0,128,96);
      tracks.push(canvas.captureStream(1).getVideoTracks()[0])}
     return new MediaStream(tracks)
    }}});
    class Peer{
     constructor(){this.connectionState='new';this.signalingState='stable';this.senders=[];this.remoteDescription=null}
     addTrack(track){const sender={track,replaceTrack:async t=>{sender.track=t}};this.senders.push(sender);return sender}
     addTransceiver(){return {sender:this.addTrack(null)}}
     getSenders(){return this.senders}
     async createOffer(){offerCount++;return {type:'offer',sdp:'synthetic-offer-'+offerCount}}
     async createAnswer(){answerCount++;return {type:'answer',sdp:'synthetic-answer-'+answerCount}}
     async setLocalDescription(d){this.localDescription=d;this.signalingState=d.type==='offer'?'have-local-offer':'stable';if(d.type==='answer')this.connect()}
     async setRemoteDescription(d){this.remoteDescription=d;this.signalingState=d.type==='offer'?'have-remote-offer':'stable';if(d.type==='answer')this.connect()}
     connect(){this.connectionState='connected';this.onconnectionstatechange?.()}
     async addIceCandidate(){}
     async getStats(){return new Map([['pair',{type:'candidate-pair',state:'succeeded',nominated:true,currentRoundTripTime:.08}],['audio',{type:'inbound-rtp',kind:'audio',packetsReceived:testPackets}]])}
     close(){this.connectionState='closed'}
    }
    window.RTCPeerConnection=Peer;
   });
   await page.route('**/identity-portrait.*',route=>{
    const name=path.basename(new URL(route.request().url()).pathname);
    return route.fulfill({status:200,contentType:name.endsWith('.css')?'text/css':'application/javascript',body:fs.readFileSync(path.join(__dirname,'../core/static/core',name))});
   });
   await page.route('**/relaxia-frame-atlas.png',route=>route.fulfill({status:200,contentType:'image/png',body:fs.readFileSync(path.join(__dirname,'../core/static/core/relaxia-frame-atlas.png'))}));
   let status=caller?'ringing':'accepted',events=caller?[]:[{id:1,kind:'offer',data:{type:'offer',sdp:'synthetic remote offer',revision:0}}],answerAttempts=0;
   await page.route('**/api/calls/synthetic/signal*',async route=>{
    const req=route.request();
    if(req.method()==='GET'){
     const after=Number(new URL(req.url()).searchParams.get('after')||0);
     return route.fulfill({json:{status,ringing_at:status==='ringing'?'fixture':null,events:events.filter(e=>e.id>after)}});
    }
    const value=req.postDataJSON();
    if(value.kind==='offer'&&caller)events.push({id:events.length+1,kind:'answer',data:{type:'answer',sdp:'synthetic answer',revision:value.data.revision}});
    if(value.kind==='answer'&&!caller&&++answerAttempts===1)return route.fulfill({status:503,json:{error:'fixture_loss'}});
    return route.fulfill({json:{ok:true}});
   });
   await page.goto(base+(caller?'/caller':'/callee'));
   return {page,accept(){status='accepted'},end(){status='ended'},answerAttempts:()=>answerAttempts};
  }
  const first=await pageFor(true),p=first.page;
  await p.locator('#state').filter({hasText:'يرنّ لدى الطرف الآخر'}).waitFor();
  assert.equal(await p.locator('#portrait').getAttribute('data-frame'),'120');
  assert.equal(await p.locator('#portrait .portrait-frame').count(),1);
  assert.equal(await p.evaluate(()=>captureCount),0);
  assert.equal(await p.locator('#mute').isDisabled(),true);
  first.accept();
  await p.waitForFunction(()=>pc?.connectionState==='connected'&&remoteRevision===0);
  assert.equal(await p.evaluate(()=>connectedMedia),false);
  await p.evaluate(()=>testPackets=15);await p.waitForFunction(()=>connectedMedia&&started!==null);
  const mic=await p.evaluate(()=>stream.getAudioTracks()[0].id);
  await p.locator('#mute').click();assert.equal(await p.evaluate(()=>stream.getAudioTracks()[0].enabled),false);
  await p.locator('#mute').click();
  await p.locator('#camera').click();await p.waitForFunction(()=>stream.getVideoTracks().length===0&&videoSender.track===null);
  await p.locator('#camera').click();await p.waitForFunction(()=>stream.getVideoTracks().length===1);
  await p.evaluate(()=>window.setNativeBackground(true));await p.waitForFunction(()=>stream.getVideoTracks().length===0&&videoSender.track===null);
  await p.evaluate(()=>window.setNativeBackground(false));await p.waitForFunction(()=>stream.getVideoTracks().length===1);
  assert.equal(await p.evaluate(()=>stream.getAudioTracks()[0].id),mic);
  await p.evaluate(()=>{pc.connectionState='disconnected';pc.onconnectionstatechange()});
  await p.locator('#retryConnection').waitFor({state:'visible'});
  await p.waitForFunction(()=>revision===1&&remoteRevision===1,null,{timeout:12000});
  await p.evaluate(()=>testPackets=30);await p.waitForFunction(()=>connectedMedia);
  first.end();await p.waitForFunction(()=>stopped&&stream.getTracks().every(t=>t.readyState==='ended'));
  await p.close();
  const second=await pageFor(false);
  await second.page.waitForFunction(()=>answerCount===1&&after===1&&pendingSdp===null,null,{timeout:10000});
  assert.equal(second.answerAttempts(),2);
  assert.equal(await second.page.evaluate(()=>answerCount),1);
  await second.page.locator('#hangup').click();
  await second.page.waitForFunction(()=>stopped&&stream.getTracks().every(t=>t.readyState==='ended'));
  console.log(JSON.stringify({ringingNoCapture:true,iceAloneNotConnected:true,inboundProofRequired:true,independentMic:true,cameraRelease:true,backgroundRelease:true,reconnectRevision:true,terminalCleanup:true,idempotentLostAnswer:true,layout:'320x480',transport:'mock signaling/stats with actual generated local tracks, not TURN'}));
 }finally{if(browser)await browser.close();await new Promise(r=>server.close(r))}
})().catch(e=>{console.error(e.stack);process.exitCode=1});
