const test=require('node:test'),assert=require('node:assert/strict');
const q=require('../core/static/core/live-video-quality.js');
class VideoPreset{constructor(width,height,maxBitrate,maxFramerate){Object.assign(this,{width,height,encoding:{maxBitrate,maxFramerate}})}}
const sdk={VideoPreset};
test('default balanced 720p, no forced Full HD',()=>{assert.deepEqual(q.plan({}),{maxHeight:720});assert.equal(q.capture(1080,'user').resolution.height,360);assert.equal(q.capture(720,'environment').facingMode,'environment')});
test('save-data, weak connection, low CPU or memory choose 360p',()=>{for(const input of [{connection:{saveData:true}},{connection:{effectiveType:'3g'}},{hardwareConcurrency:2},{deviceMemory:2}])assert.equal(q.plan(input).maxHeight,360)});
test('all active balanced layers total <= 1.9Mbps and no audio options',()=>{const p=q.publish(sdk,q.plan({}),{width:1280,height:720});assert.equal(p.simulcast,true);assert.equal(p.videoSimulcastLayers.length,2);assert.ok(p.videoEncoding.maxBitrate+p.videoSimulcastLayers.reduce((s,l)=>s+l.encoding.maxBitrate,0)<=1900000);assert.deepEqual(Object.keys(p).sort(),['simulcast','videoEncoding','videoSimulcastLayers'])});
test('lower source or constrained device caps nominal rate 640kbps',()=>{for(const p of [q.publish(sdk,{maxHeight:360},{width:640,height:360}),q.publish(sdk,{maxHeight:720},{width:360,height:640})]){assert.equal(p.videoEncoding.maxBitrate,500000);assert.equal(p.videoSimulcastLayers.length,1);assert.equal(p.videoEncoding.maxFramerate,20)}});
