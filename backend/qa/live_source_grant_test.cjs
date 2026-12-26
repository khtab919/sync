'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const live=fs.readFileSync(path.join(__dirname,'../core/static/core/live-stage.js'),'utf8');
const media=require('../core/static/core/live-media.js');
const captureStart=live.indexOf('function explicitCapturePlan('),captureEnd=live.indexOf('async function reconnect()',captureStart);
const cleanupStart=live.indexOf('function releasePrepared()'),cleanupEnd=live.indexOf('function stop(',cleanupStart);
const consentStart=live.indexOf('async function consentFreshGrant()'),consentEnd=live.indexOf('async function activateSeat()',consentStart);
assert.ok(captureStart>=0&&captureEnd>captureStart&&cleanupStart>=0&&cleanupEnd>cleanupStart&&consentStart>=0&&consentEnd>consentStart);
const code=live.slice(cleanupStart,cleanupEnd)+live.slice(captureStart,captureEnd)+live.slice(consentStart,consentEnd);
const grant=(sources,token='test-token')=>({can_publish:true,publish_sources:sources,token});
function fixture(grants,{owner=true,speaking=false,background=false,closed=false,consentAllowed=true}={}){
 const captures=[],publications=[],connections=[],stopped=[],tokenRequests=[],consents=[],elements=new Map();
 function element(id){if(!elements.has(id))elements.set(id,{hidden:false,textContent:'',classList:{remove(){},add(){}}});return elements.get(id)}
 const track=kind=>({kind,detach(){return []},stop(){stopped.push(kind)},async mute(){}});
 const fakeVideo={readyState:2,videoWidth:640,videoHeight:480,addEventListener(){},removeEventListener(){},play(){return Promise.resolve()}};
 const sdk={async createLocalVideoTrack(){captures.push('camera');return track('video')},async createLocalAudioTrack(){captures.push('microphone');return track('audio')}};
 class Room{
  constructor(){
   this.remoteParticipants=new Map();this.localParticipant={async publishTrack(t,opts){publications.push(opts.source);return {track:t}}};
  }
  on(){return this}
  removeAllListeners(){}
  async connect(url,token){connections.push(token)}
  async disconnect(){}
 }
 const ctx={Room,RoomEvent:{},Track:{Kind:{Video:'video',Audio:'audio'},Source:{Camera:'camera',Microphone:'microphone'}},ConnectionState:{Connected:'connected',Reconnecting:'reconnecting'},
  config:{owner,mode:'video',url:'ws://synthetic.invalid',token:'viewer-token'},closed,leaving:false,roomMusicBackground:background,speaking,connecting:false,room:undefined,preparedTracks:[],mediaFault:false,mediaReady:false,muted:false,cameraOff:false,facing:'user',polling:true,state:{},
  RelaxiaMedia:media,LivekitClient:sdk,renderTrack(){return fakeVideo},diagnostic(){},configurePublishing:async()=>{},updateQuickMic(){},updateRoomMusic(){},updateSpeakerControl(){},layout(){},$:element,
  api:async action=>{tokenRequests.push(action.action);if(!grants.length)throw Error('unexpected_token');const next=grants.shift();return typeof next==='function'?next(ctx):next},consent:async mode=>{consents.push(mode);return consentAllowed},setTimeout,clearTimeout,Promise,Date,Error};
 vm.createContext(ctx);vm.runInContext(code,ctx);
 return {ctx,captures,publications,connections,stopped,tokenRequests,consents,sdk,track};
}
test('camera-only publisher obtains explicit authorization before capture and refreshes token before signaling',async()=>{
 const f=fixture([grant(['camera'],'initial'),grant(['camera'],'fresh')]);
 await f.ctx.connect();
 assert.deepEqual(f.tokenRequests,['token','token']);
 assert.deepEqual(f.captures,['camera']);assert.deepEqual(f.publications,['camera']);assert.deepEqual(f.connections,['fresh']);
 assert.equal(f.ctx.mediaReady,true);assert.equal(f.ctx.speaking,true)
});
test('missing or denied grant does not open camera or microphone',async()=>{
 for(const malformed of [{can_publish:false,token:'x',publish_sources:['microphone']},{can_publish:true,token:'x'},{can_publish:true,token:'x',publish_sources:[]},null]){
  const f=fixture([malformed]);await assert.rejects(f.ctx.connect(),/stage_unavailable/);
  assert.deepEqual(f.captures,[]);assert.deepEqual(f.publications,[]);assert.deepEqual(f.connections,[])
 }
});
test('normal microphone-only and both capture plans retain allowed media, viewer has no capture',async()=>{
 for(const [sources,expected] of [[['microphone'],['microphone']],[['microphone','camera','screen_share_audio'],['camera','microphone']]]){
  const f=fixture([grant(sources),grant(sources)]);await f.ctx.connect();assert.deepEqual(f.captures,expected);assert.deepEqual(f.publications,expected)
 }
 const viewer=fixture([],{owner:false});await viewer.ctx.connect();assert.deepEqual(viewer.captures,[]);assert.deepEqual(viewer.connections,['viewer-token'])
});
test('stale session or known background state prevents all new capture',async()=>{
 const background=fixture([],{background:true});await assert.rejects(background.ctx.connect(),/background_capture_paused/);assert.deepEqual(background.captures,[]);
 const stale=fixture([ctx=>{ctx.closed=true;return grant(['microphone','camera'])}]);await stale.ctx.connect();assert.deepEqual(stale.captures,[])
});
test('late camera capture after background stops acquired track and never opens mic or signals',async()=>{
 const f=fixture([grant(['camera','microphone'])]);let resolve;
 f.sdk.createLocalVideoTrack=()=>new Promise(r=>{f.captures.push('camera');resolve=r});
 const pending=f.ctx.connect();
 await new Promise(r=>setImmediate(r));f.ctx.roomMusicBackground=true;resolve(f.track('video'));
 await assert.rejects(pending,/background_capture_paused/);
 assert.deepEqual(f.captures,['camera']);assert.deepEqual(f.stopped,['video']);assert.deepEqual(f.publications,[]);assert.deepEqual(f.connections,[])
});
test('revoked microphone between capture and fresh signaling grant stops tracks, never publishes stale grant',async()=>{
 const f=fixture([grant(['camera','microphone']),grant(['camera'])]);await assert.rejects(f.ctx.connect(),/stage_unavailable/);
 assert.deepEqual(f.captures,['camera','microphone']);assert.deepEqual(f.stopped,['video','audio']);assert.deepEqual(f.publications,[]);assert.deepEqual(f.connections,[])
});
test('camera-only consent does not prompt for microphone; changed permission cannot assume new mic grant',async()=>{
 const f=fixture([grant(['camera']),grant(['camera'])]);const g=await f.ctx.consentFreshGrant();assert.deepEqual(g.publish_sources,['camera']);assert.deepEqual(f.consents,[]);
 const upgraded=fixture([grant(['camera']),grant(['camera','microphone'])]);await assert.rejects(upgraded.ctx.consentFreshGrant(),/stage_unavailable/);assert.deepEqual(upgraded.consents,[]);
 const normal=fixture([grant(['camera','microphone']),grant(['camera','microphone'])]);await normal.ctx.consentFreshGrant();assert.deepEqual(normal.consents,['video'])
});
