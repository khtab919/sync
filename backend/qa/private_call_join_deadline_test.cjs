'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const raw=fs.readFileSync(path.join(__dirname,'../core/static/core/private-call-livekit.js'),'utf8');
const boot="if(!Room){finish('تعذّر تحميل خدمة الاتصال. حاول مجددًا.')}else poll();";
assert.ok(raw.includes(boot),'actual deployed call entry exists');
// In a synthetic environment invoke the same join entry as poll after
// acceptance. Disable only the indefinite boot poll; no source reconstruction.
const code=raw.replace(boot,'')+'\nwindow.qa={join,finish,get joining(){return joining},get current(){return callRoom},get ready(){return mediaReady},get retrySince(){return reconnectSince}};';
function fixture(video){
 const rooms=[],grants=[],nodes=new Map();
 const element=()=>({textContent:'',hidden:false,style:{},disabled:false,srcObject:null,setAttribute(){},classList:{add(){},remove(){}},querySelector(){return element()},addEventListener(){},append(){},remove(){}});
 const node=id=>{if(!nodes.has(id))nodes.set(id,element());return nodes.get(id)};
 node('config').textContent=JSON.stringify({call:'synthetic-call',token:'test-only',peerName:'مشترك تجريبي',video});
 let resolveFirst,rejectFirst;
 const first=new Promise((resolve,reject)=>{resolveFirst=resolve;rejectFirst=reject});
 class Room{
  constructor(){
   this.index=rooms.length;this.state='disconnected';this.disconnects=0;this.captures=[];this.events=new Map();
   this.remoteParticipants=new Map([['synthetic-peer',{identity:'synthetic-peer',trackPublications:new Map()}]]);
   this.localParticipant={trackPublications:new Map(),getTrackPublication(){return null},setMicrophoneEnabled:async enabled=>{this.captures.push(['mic',enabled])},setCameraEnabled:async enabled=>{this.captures.push(['camera',enabled])}};
   rooms.push(this);
  }
  on(event,handler){this.events.set(event,handler);return this}
  removeAllListeners(){this.events.clear()}
  async connect(){this.state='connecting';if(this.index===0)await first;this.state='connected'}
  async disconnect(){this.disconnects++;this.state='disconnected'}
 }
 const sdk={Room,RoomEvent:{TrackSubscribed:'track',TrackUnsubscribed:'untrack',ParticipantConnected:'peer',ParticipantDisconnected:'left',ConnectionStateChanged:'state'},Track:{Source:{Camera:'cam',Microphone:'mic'},Kind:{Audio:'audio',Video:'video'}},ConnectionState:{Connected:'connected',Disconnected:'disconnected',Reconnecting:'reconnecting'}};
 const window={LivekitClient:sdk,addEventListener(){}};
 const document={getElementById:node,querySelector:node,querySelectorAll(){return []},body:element()};
 const timers=[];
 const ctx={window,document,navigator:{mediaDevices:{}},AbortController,fetch:async(url,options)=>{
   grants.push(JSON.parse(options.body));return {ok:true,json:async()=>({token:'synthetic-ticket',url:'ws://synthetic.invalid',peer:'synthetic-peer'})};
  },setTimeout:(fn,ms)=>{timers.push(ms);return setTimeout(fn,ms===18000?8:ms)},clearTimeout,setInterval:()=>0,Date,Promise,console};
 vm.runInNewContext(code,ctx);
 return {qa:window.qa,rooms,grants,node,resolveFirst,rejectFirst,timers};
}
test('accepted private audio: stalled signaling releases poll and never captures; late room cannot disturb replacement',async()=>{
 const f=fixture(false);
 await f.qa.join();
 assert.ok(f.timers.includes(18000),'bounded actual SDK join');
 assert.equal(f.qa.joining,false);assert.equal(f.qa.current,null);assert.equal(f.qa.ready,false);
 assert.ok(f.qa.retrySince>0);assert.equal(f.rooms[0].disconnects,1);assert.equal(f.rooms[0].events.size,0);
 assert.deepEqual(f.rooms[0].captures,[]);assert.match(f.node('state').textContent,/إعادة المحاولة/);
 await f.qa.join();
 const replacement=f.rooms[1];assert.equal(f.qa.current,replacement);assert.equal(f.qa.ready,true);
 assert.deepEqual(replacement.captures,[['mic',true]]);assert.equal(replacement.disconnects,0);
 f.resolveFirst();await new Promise(r=>setImmediate(r));
 assert.equal(f.rooms[0].disconnects,2,'late successful old SDK connection is explicitly torn down again');
 assert.deepEqual(f.rooms[0].captures,[]);assert.equal(replacement.disconnects,0);assert.equal(f.qa.current,replacement);
 assert.equal(f.grants.length,2);assert.ok(f.grants.every(x=>x.kind==='media_token'),'retry obtains server-authorized media token, never a hangup');
});
test('accepted private video: rejected stale handshake remains handled; successful retry enables intended media only',async()=>{
 const f=fixture(true);await f.qa.join();
 assert.deepEqual(f.rooms[0].captures,[]);assert.equal(f.qa.joining,false);
 f.rejectFirst(Error('late_transport_failure'));await new Promise(r=>setImmediate(r));
 await f.qa.join();assert.deepEqual(f.rooms[1].captures,[['mic',true],['camera',true]]);
 assert.equal(f.qa.ready,true);assert.equal(f.rooms[0].disconnects,1);
});
test('ending while private signaling is pending never captures or resurrects call',async()=>{
 const f=fixture(true);const joining=f.qa.join();await new Promise(r=>setImmediate(r));
 assert.equal(f.rooms.length,1);f.qa.finish('انتهت المكالمة');f.resolveFirst();await joining;
 assert.equal(f.qa.current,null);assert.equal(f.qa.ready,false);assert.equal(f.qa.joining,false);
 assert.deepEqual(f.rooms[0].captures,[]);assert.ok(f.rooms[0].disconnects>=2);
});
