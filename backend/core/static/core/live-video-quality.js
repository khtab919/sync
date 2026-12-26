/* Pilot policy only. No captures, network calls or audio options. */
(function(root){
 'use strict';
 function plan(navigatorLike={}){
  const connection=navigatorLike.connection||{};
  const limited=connection.saveData===true||['slow-2g','2g','3g'].includes(connection.effectiveType)||
   (navigatorLike.hardwareConcurrency>0&&navigatorLike.hardwareConcurrency<=2)||
   (navigatorLike.deviceMemory>0&&navigatorLike.deviceMemory<=2);
  return {maxHeight:limited?360:720};
 }
 function capture(height,facing){
  const h=height===720?720:360;
  return {facingMode:facing,resolution:{width:h===720?1280:640,height:h,frameRate:h===720?30:20}};
 }
 function publish(sdk,policy,settings){
  const sourceHeight=settings&&Math.min(settings.width||0,settings.height||0);
  const limited=policy.maxHeight<=360||(sourceHeight>0&&sourceHeight<540);
  // Keep the aggregate nominal ceiling under 2 Mbps even with all layers.
  // The SDK's congestion control and adaptiveStream/dynacast choose active layers.
  const low=new sdk.VideoPreset(320,180,140000,15);
  return {simulcast:true,videoEncoding:{maxBitrate:limited?500000:1350000,maxFramerate:limited?20:30},
   videoSimulcastLayers:limited?[low]:[low,new sdk.VideoPreset(640,360,400000,20)]};
 }
 const api={plan,capture,publish};
 if(typeof module==='object'&&module.exports)module.exports=api;
 else root.RelaxiaVideoQuality=api;
})(globalThis);
