(() => {
'use strict';
const $=id=>document.getElementById(id),status=$('web-status'),say=t=>{if(status)status.textContent=t}, csrf=()=>document.querySelector('[name=csrfmiddlewaretoken]')?.value||'';
async function api(path,method='GET',data=null,query=''){
 const r=await fetch('/web/api/'+path+'/'+query,{method,credentials:'same-origin',headers:{'Content-Type':'application/json','X-CSRFToken':csrf()},body:data?JSON.stringify(data):undefined,cache:'no-store'});
 let v;try{v=await r.json()}catch(_){throw Error('الخدمة غير متاحة أو انتهت الجلسة.')}
 if(!r.ok)throw Error(({authentication_required:'انتهت الجلسة.',web_financial_actions_disabled:'العمليات المالية غير مفعّلة من الويب.',calls_setup_required:'خادم المكالمات غير جاهز.',paid_booking_required:'يتطلب الحساب حجزًا من التطبيق.',too_many_attempts:'محاولات كثيرة.'})[v.error]||'تعذر التنفيذ: '+String(v.error||r.status));return v;
}
function el(t,txt,cl){const a=document.createElement(t);if(txt!=null)a.textContent=String(txt);if(cl)a.className=cl;return a}
function button(t,fn){const b=el('button',t,'secondary');b.type='button';b.onclick=async()=>{b.disabled=true;try{await fn()}catch(e){say(e.message)}finally{b.disabled=false}};return b}
function tile(parent,title,detail){const a=el('article',null,'card');a.append(el('h3',title),el('p',detail));parent.append(a);return a}
function room(parent,id){const f=el('form');f.method='POST';f.action='/web/session-room/';for(const [name,value] of [['csrfmiddlewaretoken',csrf()],['id',id],['action','call_join']]){const i=el('input');i.type='hidden';i.name=name;i.value=value;f.append(i)}f.append(el('button','فتح المكالمة','primary'));parent.append(f)}
const list=$('web-list'),page=$('web-panel')?.dataset.page;let peer=null;
async function dial(p,mode,a){const c=await api('calls','POST',{peer_id:p,mode});say('تم إنشاء طلب المكالمة.');room(a,c.id)}
async function chat(p){peer=p.id;$('chat-panel').hidden=false;$('chat-peer').textContent=publicName(p);await refresh()}
async function refresh(){if(!peer)return;const v=await api('messages/'+peer),target=$('chat-messages');target.replaceChildren();for(const m of [...v.items].reverse()){const a=tile(target,m.sender_name||'',m.body||'');if(m.media_locked)a.append(el('small','مرفق مدفوع مقفل'));else if(m.attachment_mime)a.append(el('small','مرفق — العرض من التطبيق'))}}
function publicName(p){const n=String(p.display_name||'').trim(),id=String(p.public_id||'');return n&&!n.startsWith('@')&&!/@?member_[0-9a-f]{16}/i.test(n)?n:/^[1-9][0-9]{4}$/.test(id)?'ID: '+id:'مستخدم Relaxia'}
function person(target,p){const a=tile(target,publicName(p),p.last_message||('المستوى '+(p.level||'—')));if(page==='messages')a.append(button('المحادثة',()=>chat(p)));a.append(button('اتصال صوتي',()=>dial(p.id,'audio',a)),button('اتصال فيديو',()=>dial(p.id,'video',a)))}
async function incoming(){const v=await api('calls');list.replaceChildren();if(!v.available)list.append(el('p','خادم المكالمات غير جاهز.'));if(v.incoming){const a=tile(list,v.incoming.caller_name,'مكالمة واردة');a.append(button('قبول',async()=>{await api('calls/'+v.incoming.id,'POST',{action:'accept'});room(a,v.incoming.id)}),button('رفض',async()=>{await api('calls/'+v.incoming.id,'POST',{action:'reject'});await incoming()}))}else list.append(el('p','لا توجد مكالمات واردة.'))}
async function notify(){const v=await api('notifications');list.replaceChildren();list.append(el('p','غير مقروء: '+v.unread));for(const n of v.items){const a=tile(list,n.title,n.body);a.append(el('small',n.created_at));if(!n.read_at)a.append(button('تحديد كمقروء',async()=>{await api('notifications','POST',{ids:[n.id]});await notify()}))}}
async function store(){const v=await api('store');list.replaceChildren();list.append(el('h3','حزم الكوينز'));const p=el('div',null,'cards');list.append(p);for(const x of v.packages)tile(p,x.coins+' كوين','نقاط مكافأة: '+x.bonus);list.append(el('h3','الهدايا المتاحة'));const g=el('div',null,'cards');list.append(g);for(const x of v.gifts)tile(g,x.name,x.price_cents+' كوين')}
function form(id,fn){const f=$(id);if(!f)return;f.addEventListener('submit',async e=>{e.preventDefault();const b=f.querySelector('button');if(b)b.disabled=true;say('جارٍ التحقق…');try{await fn(new FormData(f),f)}catch(e){say(e.message)}finally{if(b)b.disabled=false}})}
form('account-search',async f=>{const v=await api('accounts/search','GET',null,'?q='+encodeURIComponent(f.get('q'))),t=$('search-results');t.replaceChildren();for(const p of v.items)person(t,p);if(!v.items.length)t.append(el('p','لا توجد نتائج.'));say('')});
form('message-send',async(f,element)=>{if(!peer)throw Error('اختر محادثة.');await api('messages/'+peer,'POST',{body:String(f.get('body')),client_key:crypto.randomUUID()});element.reset();await refresh();say('تم الإرسال.')});
form('profile-edit',async f=>{await api('me','PATCH',{display_name:String(f.get('display_name')),bio:String(f.get('bio'))});say('تم الحفظ. حدّث الصفحة.')});
const kind=$('publish-kind');function change(){if(!kind)return;const service=kind.value==='service';$('service-category').hidden=!service;$('publish-title').hidden=!service;$('publish-form').elements.media.accept=kind.value==='reel'?'video/mp4':'image/jpeg,image/png,image/webp'}kind?.addEventListener('change',change);change();
const base64=file=>new Promise((resolve,reject)=>{const r=new FileReader();r.onload=()=>resolve(String(r.result).split(',')[1]);r.onerror=()=>reject(Error('تعذر قراءة الملف.'));r.readAsDataURL(file)});
form('publish-form',async(f,element)=>{const k=f.get('kind'),file=f.get('media'),price=Number(f.get('price')),desc=String(f.get('description')||'');if(!file?.size||file.size>(k==='reel'?20:8)*1024*1024)throw Error('اختر ملفًا صالحًا ضمن الحد.');if(!Number.isSafeInteger(price)||price<0)throw Error('السعر غير صالح.');if(k==='service'&&(price<1||desc.length<10||String(f.get('title')).length<3))throw Error('أدخل عنوانًا ووصفًا وسعرًا صحيحًا.');const u=await api('upload','POST',{purpose:k==='service'?'offer':k==='reel'?'reel':'paid_photo',data:await base64(file)});const common={price_cents:price,owner_only:f.get('owner_only')==='on'};const r=k==='service'?await api('services','POST',{...common,image_id:u.id,title:String(f.get('title')),description:desc,category:String(f.get('category')),publish_key:crypto.randomUUID()}):await api(k==='reel'?'reels':'paid-posts','POST',{...common,media_id:u.id,caption:desc});say(r.id?'تم حفظ المنشور على الخادم.':'تم استلام الطلب.');element.reset();change()});
(async()=>{try{if(page==='messages'){const v=await api('conversations');for(const p of v.items)person(list,p);if(!v.items.length)list.append(el('p','لا توجد محادثات. ابحث عن حساب.'))}else if(page==='notifications')await notify();else if(page==='store')await store();else if(page==='calls')await incoming()}catch(e){say(e.message)}})();
const viewer = $('viewer');
if (viewer) {
  const player = viewer.querySelector('video');
  const notice = viewer.querySelector('p');
  const previews = new IntersectionObserver(entries => {
    for (const {target, isIntersecting} of entries) {
      if (!isIntersecting) continue;
      previews.unobserve(target);
      if (navigator.connection?.saveData) continue;
      const video = el('video');
      video.muted = video.playsInline = true;
      video.preload = 'metadata';
      video.onloadedmetadata = () => { video.currentTime = Number.isFinite(video.duration) ? Math.min(1, video.duration / 3) : 0; };
      video.onerror = () => video.remove();
      video.src = target.dataset.src;
      target.prepend(video);
    }
  });
  for (const clip of document.querySelectorAll('button.clip')) {
    const image = clip.querySelector('img');
    if (image) {
      const fallback = () => { image.remove(); previews.observe(clip); };
      image.onerror = fallback;
      if (image.complete && !image.naturalWidth) fallback();
    } else previews.observe(clip);
    clip.onclick = () => {
      player.poster = clip.querySelector('img')?.src || '';
      player.src = clip.dataset.src;
      viewer.showModal();
      notice.textContent = 'جارٍ التحميل…';
      player.play().catch(() => { if (viewer.open) notice.textContent = 'اضغط للتشغيل أو أعد المحاولة'; });
    };
  }
  player.onplaying = () => { notice.textContent = ''; };
  player.onerror = () => { notice.textContent = 'تعذّر تحميل الفيديو'; };
  viewer.querySelector('button').onclick = () => viewer.close();
  viewer.onclose = () => { player.pause(); player.removeAttribute('src'); player.load(); };
}
document.addEventListener('play', event => {
  if (event.target.tagName === 'VIDEO') {
    document.querySelectorAll('video').forEach(v => { if (v !== event.target) v.pause(); });
  }
},true);
document.addEventListener('visibilitychange', () => {
  if (document.hidden) document.querySelectorAll('video').forEach(v => v.pause());
});
for (const post of document.querySelectorAll('[data-photo]')) {
  const path = 'photos/'+post.dataset.photo+'/';
  const note = post.querySelector('[role=status]');
  function action(control, fn) {
    if (!control) return;
    control.onclick = async () => {
      note.textContent = '';
      control.disabled = true;
      try { await fn(control); }
      catch (err) { if (err.name !== 'AbortError') note.textContent = err.message; }
      finally { control.disabled = false; }
    };
  }
  action(post.querySelector('[data-share]'), async () => {
    const url = new URL('?view=photos&before='+(BigInt(post.dataset.photo)+1n)+'#'+post.id,location.href).href;
    if (navigator.share) await navigator.share({url});
    else { await navigator.clipboard.writeText(url); note.textContent = 'تم نسخ رابط الصورة'; }
  });
  action(post.querySelector('[data-like]'), async b => {
    const v = await api(path+'like','POST',{liked:b.getAttribute('aria-pressed') !== 'true'});
    b.setAttribute('aria-pressed',String(v.liked));
  });
  const panel = post.querySelector('section');
  if (!panel) continue;
  const render = data => panel.querySelector('div').replaceChildren(...data.items.map(c => el('p',c.name+' · '+c.body)));
  action(post.querySelector('[data-comments]'), async b => {
    if (panel.hidden) render(await api(path+'comments'));
    panel.hidden = !panel.hidden;
    b.setAttribute('aria-expanded',String(!panel.hidden));
  });
  panel.querySelector('form').onsubmit = async e => {
    e.preventDefault();
    const field = panel.querySelector('input');
    const send = panel.querySelector('button');
    if (!field.value.trim() || send.disabled) return;
    send.disabled = field.disabled = true;
    try {
      render(await api(path+'comments','POST',{body:field.value.trim()}));
      field.value = note.textContent = '';
    } catch(err) { note.textContent = err.message; }
    finally { send.disabled = field.disabled = false; }
  };
}
})();
