/* Canonical same-origin awarded frame renderer for call identity only.
   A raw custom frame URL is never accepted. */
(function(root){
'use strict';
const openings=[[.5488,.4829,.3149],[.5341,.4888,.3054],[.4996,.518,.2887],
 [.4531,.496,.2789],[.4393,.5042,.292],[.5358,.4702,.276],[.5284,.4652,.269],
 [.4773,.4833,.2772],[.4539,.4785,.258],[.4342,.4766,.2601]];
const bounds=[[.1212,.0455,.9798,.9141],[.0907,.0455,.9824,.8965],[.0657,.0101,.9343,.9066],
 [0,.0051,.9144,.9066],[0,.0303,.8967,.9217],[.0429,0,1,.9194],
 [.0882,.0025,.9798,.9144],[.0505,0,.9141,.9169],[0,0,.9169,.9395],[0,0,.8892,.932]];
function frameId(raw){return Number.isInteger(raw)&&raw>=110&&raw<=200&&raw%10===0?raw:0}
function render(node,user={}){
 if(!node)return;
 const frame=frameId(user.selected_frame),avatar=typeof user.avatar_url==='string'&&/^https:\/\//.test(user.avatar_url)?user.avatar_url:'';
 const key=JSON.stringify([user.name||'',avatar,frame]);if(node.dataset.portrait===key)return;
 node.dataset.portrait=key;node.dataset.frame=String(frame);
 node.classList.add('relaxia-identity-portrait');node.classList.toggle('has-selected-frame',!!frame);
 const face=document.createElement('span');face.className='portrait-face';face.setAttribute('aria-hidden','true');
 node.replaceChildren(face);
 if(avatar){const img=document.createElement('img');img.alt='';img.decoding='async';img.src=avatar;img.onerror=()=>img.remove();face.append(img)}
 if(!frame)return;
 const index=(frame-110)/10,[x,y,r]=openings[index],scale=.258/r,clip=bounds[index];
 face.style.left='50%';face.style.top='53%';face.style.width='55%';
 const ornament=document.createElement('span');ornament.className='portrait-frame';ornament.setAttribute('aria-hidden','true');
 ornament.style.left=((.5-x*scale)*100)+'%';ornament.style.top=((.53-y*scale)*100)+'%';
 ornament.style.width=(scale*100)+'%';ornament.style.height=(scale*100)+'%';
 ornament.style.backgroundPosition=(index%5*25)+'% '+(Math.floor(index/5)*100)+'%';
 ornament.style.clipPath='inset('+[clip[1],1-clip[2],1-clip[3],clip[0]].map(x=>Math.max(0,x*100)+'%').join(' ')+')';
 node.append(ornament);
}
root.RelaxiaIdentityPortrait={render,frameId};
})(window);
