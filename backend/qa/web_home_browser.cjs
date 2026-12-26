const { chromium } = require('playwright');
const { execFileSync } = require('node:child_process');
const assert = require('node:assert/strict');
const path = require('node:path');
const root = path.resolve(__dirname, '..');
const html = execFileSync('python', ['-c', `
import django
django.setup()
from django.template.loader import render_to_string
print(render_to_string('core/web_portal.html', {
    'person': {'name':'حساب اختبار'}, 'page':'feed', 'full_enabled':True,
    'rooms':[{'id':str(i),'name':'اختبار','viewers':0} for i in range(7)],
    'suggestions':[{'id':i,'name':'اختبار','video':'/clip.mp4'} for i in range(6)],
    'community':[{'id':1,'name':'اختبار','comments':True}]
}))
`], {cwd:root,env:{...process.env,DJANGO_SETTINGS_MODULE:'config.settings'}});
(async()=>{
 const browser = await chromium.launch({channel:'chrome'});
 try {
  const page = await browser.newPage();
  const errors = [];
  page.on('pageerror', e=>errors.push(e.message));
  page.setDefaultTimeout(6000);
  const clipPath = path.join(process.env.RUNNER_TEMP,'web-home.mp4');
  execFileSync('ffmpeg',['-v','error','-f','lavfi','-i','testsrc2=size=180x240:rate=10','-t','4','-c:v','libx264','-movflags','faststart','-y',clipPath]);
  await page.route('**/*', route=>{
    const url = new URL(route.request().url()).pathname;
    if(url==='/web/')return route.fulfill({body:html,contentType:'text/html; charset=utf-8'});
    if(url==='/clip.mp4')return route.fulfill({path:clipPath,contentType:'video/mp4'});
    if(url.startsWith('/web/api/'))return route.fulfill({json:{liked:true,items:[{name:'Name',body:'Hello'}]}});
    if(['/static/core/web-full.js','/static/core/web-portal.css'].includes(url))return route.fulfill({path:path.join(root,'core',url)});
    return route.abort();
  });
  await page.goto('https://local.test/web/');
  for(const width of [320,360,390,430,768]){
    await page.setViewportSize({width,height:800});
    for(const [selector,count] of [['.clip',4],['.broadcasts form',5]]){
      const visible=await page.locator(selector).evaluateAll(nodes=>nodes.filter(n=>{
        const rect=n.getBoundingClientRect(), parent=n.parentElement.getBoundingClientRect();
        return rect.left>=parent.left-1 && rect.right<=parent.right+1;
      }).length);
      assert.equal(visible,count,selector+' at '+width);
    }
    assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
  }
  await page.waitForFunction(()=>document.querySelector('.clip video')?.readyState>=2);
  await page.locator('.clip').first().click();
  await page.waitForFunction(()=>document.querySelector('dialog video').currentTime>0);
  await page.keyboard.press('Escape');
  await page.waitForFunction(()=>!document.querySelector('dialog video').hasAttribute('src'));
  await page.click('[data-like]');
  await page.waitForSelector('[aria-pressed=true]');
  await page.click('[data-comments]');
  await page.fill('.photo input','Hello');
  await page.click('.photo form button');
  await page.waitForSelector('text=Hello');
  assert.deepEqual(errors,[]);
  console.log('Web home: layout, video fallback, playback, close, like and comments passed');
 } finally {await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1});
