'use strict';
const test=require('node:test'),assert=require('node:assert/strict'),vm=require('node:vm'),fs=require('node:fs'),path=require('node:path');
const src=fs.readFileSync(path.join(__dirname,'../core/static/core/live-stage.js'),'utf8');
const code=src.slice(src.indexOf('function createRoomEndFlow('),src.indexOf('const roomEndFlow='));
const make=vm.runInNewContext(code+';createRoomEndFlow');
function element(){return {disabled:false,textContent:'',listeners:{},attrs:{},addEventListener(k,f){this.listeners[k]=f},setAttribute(k,v){this.attrs[k]=v},focus(){this.focused=true}}}
function fixture(owner=true){
 const dialog={...element(),open:false,showModal(){this.open=true},close(){this.open=false}};
 const confirmButton=element(),cancelButton=element(),status=element();let calls=0,closes=0,release,reject;
 const flow=make({owner,dialog,confirmButton,cancelButton,status,mayOpen:()=>true,beforeOpen(){},send(){calls++;return new Promise((res,rej)=>{release=res;reject=rej})},onEnded(){closes++}});
 return {dialog,confirmButton,cancelButton,status,flow,get calls(){return calls},get closes(){return closes},success(v={status:'ended'}){release(v)},fail(){reject(Error('network'))}};
}
test('cancel and viewer never request end; focus cancel by default',()=>{const a=fixture();assert.equal(a.flow.open(),true);assert.equal(a.cancelButton.focused,true);a.flow.cancel();assert.equal(a.calls,0);assert.equal(a.closes,0);assert.equal(a.dialog.open,false);const b=fixture(false);assert.equal(b.flow.open(),false);assert.equal(b.calls,0)});
test('single pending confirmation, no close until exact acknowledgement',async()=>{const a=fixture();a.flow.open();const pending=a.flow.confirm();await a.flow.confirm();assert.equal(a.calls,1);assert.equal(a.flow.cancel(),false);assert.equal(a.closes,0);assert.equal(a.confirmButton.disabled,true);assert.equal(a.cancelButton.disabled,true);let prevented=false;a.dialog.listeners.cancel({preventDefault(){prevented=true}});assert.equal(prevented,true);assert.equal(a.dialog.open,true);a.success();await pending;assert.equal(a.closes,1);assert.equal(a.dialog.open,false);await a.flow.confirm();assert.equal(a.calls,1)});
test('transport failure and non-ended response preserve room; retry explicit only',async()=>{const a=fixture();a.flow.open();let p=a.flow.confirm();a.fail();await p;assert.equal(a.dialog.open,true);assert.equal(a.closes,0);assert.equal(a.calls,1);assert.equal(a.confirmButton.disabled,false);assert.match(a.status.textContent,/لم نتلقّ/);p=a.flow.confirm();a.success({status:'active'});await p;assert.equal(a.closes,0);assert.equal(a.calls,2);a.flow.cancel();assert.equal(a.dialog.open,false)});
test('actual X and menu route same controller, no browser confirm or duplicate direct end',()=>{assert.match(src,/\$\('exit'\)\.onclick=\(\)=>\{if\(config\.owner\)roomEndFlow\.open\(\);else leave\(\)\}/);assert.match(src,/إنهاء البث للجميع',\(\)=>roomEndFlow\.open\(\)/);assert.equal((src.match(/api\(\{action:'end'\}\)/g)||[]).length,1)});
