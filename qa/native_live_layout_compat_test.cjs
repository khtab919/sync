'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const kotlin=fs.readFileSync(path.resolve(__dirname,'../app/src/main/java/com/example/ui/screens/LiveControlsRecovery.kt'),'utf8');
const script=kotlin.match(/relaxiaLiveFooterRepairScript\(\): String = """([\s\S]*?)"""\.trimIndent\(\)/)?.[1];
assert.ok(script,'test executes actual bundled Kotlin JavaScript, not a copied implementation');
const origin='https://relaxia-test.invalid', css='/static/core/royal-room.css?v=rooms-controls-24-royal5-transcript-', js='/static/core/live-stage.js?v=direct-library-1-transcript-';
function run(links,scripts){
 const mutations=[];
 const stage={querySelector(selector){mutations.push('legacy-footer:'+selector);return null}};
 const input={setAttribute(name,value){mutations.push(name+'='+value)}};
 const result=vm.runInNewContext(script,{URL,window:{location:{origin}},document:{
  baseURI:origin+'/api/live/synthetic/room',getElementById(id){return id==='stage'?stage:id==='text'?input:null},
  createElement(tag){assert.equal(tag,'style');return {}},head:{appendChild(n){mutations.push(n.id)}},
  querySelectorAll(selector){return (selector==='link[href]'?links:scripts).map(raw=>({getAttribute(){return raw}}))}
 }});
 return {result,mutations};
}
test('modern paired actual transcript markers preserve server structure, only set input action hint',()=>{
 assert.deepEqual(run([css+'3'],[js+'2']),{result:'modern-layout',mutations:['enterkeyhint=send','relaxia-native-modern-focus-hint']});
 assert.deepEqual(run([css+'4-extra'],[js+'3-future']),{result:'modern-layout',mutations:['enterkeyhint=send','relaxia-native-modern-focus-hint']});
});
test('mixed, legacy, external and wrong-path assets retain compatibility path',()=>{
 for(const [links,scripts] of [
  [[css+'2'],[js+'2']],[[css+'3'],[js+'1']],[[css+'3'],[]],
  [['https://external.invalid'+css+'3'],[js+'2']],
  [['/other/royal-room.css?v=transcript-3'],[js+'2']],
  [['/static/core/royal-room.css?v=rooms-controls-24'],[js+'2']]
 ])assert.deepEqual(run(links,scripts),{result:'missing-footer',mutations:['legacy-footer:footer']});
});
