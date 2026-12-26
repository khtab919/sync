(() => {
  'use strict';
  const get = id => document.getElementById(id);
  const duration=get('pk-duration'), timer=get('pk-timer'), start=get('pk-start'), reset=get('pk-reset'), state=get('pk-state'), a=get('pk-add-a'), b=get('pk-add-b');
  if(!duration||!timer||!start||!reset||!state||!a||!b)return;
  let scores=[0,0], deadline=0, ticker=0;
  function render(ms=Number(duration.value)*1000) {
    const t=Math.max(0,Math.ceil(ms/1000));
    timer.textContent=String(Math.floor(t/60)).padStart(2,'0')+':'+String(t%60).padStart(2,'0');
    get('pk-score-a').textContent=String(scores[0]);
    get('pk-score-b').textContent=String(scores[1]);
    get('pk-meter').style.width=(scores[0]+scores[1]?scores[0]*100/(scores[0]+scores[1]):50)+'%';
  }
  function stop(label) {clearInterval(ticker);ticker=0;deadline=0;a.disabled=b.disabled=true;duration.disabled=false;start.disabled=false;state.textContent=label;}
  function tick() {const ms=deadline-Date.now();render(ms);if(ms<=0)stop(scores[0]===scores[1]?'تعادل تجريبي':scores[0]>scores[1]?'الفريق الأول — نتيجة تجريبية':'الفريق الثاني — نتيجة تجريبية');}
  function clear() {stop('جاهز');scores=[0,0];render();}
  start.addEventListener('click',()=>{if(deadline)return;scores=[0,0];deadline=Date.now()+Number(duration.value)*1000;a.disabled=b.disabled=false;duration.disabled=true;start.disabled=true;state.textContent='محاكاة جارية';tick();ticker=setInterval(tick,250);});
  reset.addEventListener('click',clear);
  duration.addEventListener('change',clear);
  [a,b].forEach((btn,i)=>btn.addEventListener('click',()=>{if(deadline>Date.now()){scores[i]++;tick();}}));
  window.addEventListener('pagehide',()=>clearInterval(ticker));
  clear();
})();
