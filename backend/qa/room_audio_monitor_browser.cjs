'use strict';
// Real Chromium WebAudio. One synthetic non-musical tone, no external media or user accounts.
// Local loopback observes the exact MediaStreamTrack handed to the LiveKit publisher;
// the separate SFU test verifies actual network RTP with two participants.
const {chromium}=require('playwright'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const tone=()=>{
 const rate=16000,n=rate*30,b=Buffer.alloc(44+n*2);
 b.write('RIFF',0);b.writeUInt32LE(b.length-8,4);b.write('WAVEfmt ',8);b.writeUInt32LE(16,16);
 b.writeUInt16LE(1,20);b.writeUInt16LE(1,22);b.writeUInt32LE(rate,24);b.writeUInt32LE(rate*2,28);
 b.writeUInt16LE(2,32);b.writeUInt16LE(16,34);b.write('data',36);b.writeUInt32LE(n*2,40);
 for(let i=0;i<n;i++)b.writeInt16LE(Math.round(8000*Math.sin(2*Math.PI*440*i/rate)),44+i*2);return b;
};
(async()=>{
 const browser=await chromium.launch({headless:true,...(process.env.CAPTURE_CHROMIUM?{executablePath:process.env.CAPTURE_CHROMIUM}:{}),args:['--no-sandbox','--disable-dev-shm-usage','--autoplay-policy=no-user-gesture-required']});
 try{
  const page=await browser.newPage();await page.setContent('<main id="music"></main>');
  await page.addScriptTag({content:fs.readFileSync(path.join(__dirname,'../core/static/core/room-audio.js'),'utf8')});
  await page.evaluate(()=>{
   const createMediaElementSource=AudioContext.prototype.createMediaElementSource,createGain=AudioContext.prototype.createGain;
   AudioContext.prototype.createMediaElementSource=function(...args){this.syntheticRoomAudio=true;return createMediaElementSource.apply(this,args)};
   AudioContext.prototype.createGain=function(...args){
    const gain=createGain.apply(this,args),ctx=this,connect=gain.connect;
    gain.connect=function(dest,...rest){
     if(ctx.syntheticRoomAudio&&dest===ctx.destination){
      const analyser=ctx.createAnalyser(),silent=createGain.call(ctx);silent.gain.value=0;
      connect.call(gain,analyser);analyser.connect(silent);silent.connect(ctx.destination);
      window.qaMonitor={ctx,gain,analyser};
     }
     return connect.call(gain,dest,...rest);
    };return gain;
   };
   window.qaRms=a=>{const samples=new Float32Array(a.fftSize);a.getFloatTimeDomainData(samples);return Math.sqrt(samples.reduce((sum,x)=>sum+x*x,0)/samples.length)};
   window.qaAllowed=true;window.qaPublished=0;window.qaUnpublished=0;
   window.qaMusic=RelaxiaRoomAudio.create({allowed:()=>qaAllowed,source:'screen_share_audio',participant:()=>({
    publishTrack:async(track,opts)=>{
     if(opts.source!=='screen_share_audio')throw Error('wrong source');qaPublished++;window.qaTrack=track;
     const ctx=new AudioContext(),analyser=ctx.createAnalyser(),silent=ctx.createGain();silent.gain.value=0;
     ctx.createMediaStreamSource(new MediaStream([track])).connect(analyser);analyser.connect(silent);silent.connect(ctx.destination);
     window.qaRemote={ctx,analyser};await ctx.resume();
    },
    unpublishTrack:async()=>{qaUnpublished++;await window.qaRemote?.ctx.close().catch(()=>{})}
   })});qaMusic.mount(document.getElementById('music'));
  });
  const allow=()=>page.getByRole('checkbox',{name:'أؤكد أن لدي حق بث الملف المختار'}).check();
  const file=()=>page.locator('input[type=file]');
  const button=name=>page.getByRole('button',{name,exact:true});
  const wait=(host,remote)=>page.waitForFunction(({host,remote})=>{
   if(!window.qaMonitor||!window.qaRemote)return false;
   const a=qaRms(qaMonitor.analyser),b=qaRms(qaRemote.analyser);
   return(host?a>.01:a<.004)&&(remote?b>.01:b<.004);
  },{host,remote},{timeout:15000,polling:100});
  await allow();
  await file().setInputFiles({name:'invalid.wav',mimeType:'audio/wav',buffer:Buffer.from('not wave')});
  await button('تشغيل').click();
  await page.getByText('تعذّر قراءة المقطع أو فك صيغته.',{exact:false}).waitFor();
  assert.equal(await page.evaluate(()=>qaPublished),0,'invalid decode must not publish');
  await file().setInputFiles({name:'synthetic-tone.wav',mimeType:'audio/wav',buffer:tone()});
  assert.equal(await page.evaluate(()=>qaPublished),0,'selection must not publish');
  await button('تشغيل').click();await wait(true,true);
  assert.equal(await page.evaluate(()=>qaPublished),1);
  const monitor=page.getByRole('checkbox',{name:'استمع على هاتفي'});assert.equal(await monitor.isChecked(),true);
  await monitor.uncheck();await wait(false,true);await monitor.check();await wait(true,true);
  const slider=(name,value)=>page.getByRole('slider',{name,exact:true}).evaluate((el,v)=>{el.value=String(v);el.dispatchEvent(new Event('input'))},value);
  await slider('مستوى الاستماع على هاتفي',0);await wait(false,true);
  await slider('مستوى الاستماع على هاتفي',50);await wait(true,true);
  await slider('مستوى الموسيقى',0);await wait(true,false);
  await slider('مستوى الموسيقى',80);await wait(true,true);
  await button('إيقاف مؤقت').click();await wait(false,false);
  await button('استئناف').click();await wait(true,true);
  assert.equal(await page.evaluate(()=>qaPublished),1,'gain/mute/pause cannot republish');
  await button('إيقاف').click();
  await page.waitForFunction(()=>qaTrack.readyState==='ended'&&qaMonitor.ctx.state==='closed'&&qaUnpublished===1);
  console.log('PASS actual Chromium decoded host monitor + outgoing independent audio track; invalid decode, gain/mute/pause/resume/stop with one publication');
 }finally{await browser.close()}
})().catch(e=>{console.error(e.stack);process.exitCode=1});
