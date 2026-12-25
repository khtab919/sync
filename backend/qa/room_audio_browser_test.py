"""Synthetic non-musical test tone; actual WebAudio output, mocked SDK publish.
Optional ROOM_AUDIO_RTP=1 exercises independent local peer; requires working ICE.
Requires Playwright and a local Chromium binary. Never contacts a remote room."""
import io, math, os, struct, wave
from pathlib import Path
from playwright.sync_api import sync_playwright
tone=io.BytesIO()
with wave.open(tone,'wb') as wav:
    wav.setparams((1,2,16000,0,'NONE','not compressed'))
    wav.writeframes(b''.join(struct.pack('<h',int(9000*math.sin(2*math.pi*440*i/16000))) for i in range(16000*15)))
with sync_playwright() as p:
    browser=p.chromium.launch(executable_path=os.environ.get('CHROMIUM_PATH'),args=['--no-sandbox','--autoplay-policy=no-user-gesture-required','--allow-loopback-in-peer-connection','--disable-features=WebRtcHideLocalIpsWithMdns'])
    page=browser.new_page(viewport={'width':320,'height':480})
    page.set_content('<html lang="ar" dir="rtl"><body><div id="root"></div></body></html>')
    page.add_script_tag(path=str(Path(__file__).resolve().parents[1]/'core/static/core/room-audio.js'))
    page.evaluate('testRtp='+('true' if os.environ.get('ROOM_AUDIO_RTP')=='1' else 'false'))
    page.evaluate("""() => {
      window.permitted=true;window.published=0;window.unpublished=0;window.micCalls=0;
      const pc1=new RTCPeerConnection(),pc2=new RTCPeerConnection();
      window.pc1=pc1;window.pc2=pc2;
      const gather=pc=>new Promise(resolve=>{if(pc.iceGatheringState==='complete')return resolve();
       const done=()=>{if(pc.iceGatheringState==='complete'){pc.removeEventListener('icegatheringstatechange',done);resolve()}};
       pc.addEventListener('icegatheringstatechange',done);setTimeout(resolve,2500)});
      window.gather=gather;
      function analyse(track){const ctx=new AudioContext();ctx.resume();const analyser=ctx.createAnalyser();
        const silence=ctx.createGain();silence.gain.value=0;ctx.createMediaStreamSource(new MediaStream([track])).connect(analyser);analyser.connect(silence);silence.connect(ctx.destination);window.analyser=analyser;}
      pc2.ontrack=e=>analyse(e.track);
      window.peer={
        async publishTrack(track,opts){if(opts.source!=='screen_share_audio')throw Error('wrong source');
          window.published++;window.sentTrack=track;if(!window.testRtp){analyse(track);return;}window.sender=pc1.addTrack(track);
          await pc1.setLocalDescription(await pc1.createOffer());await gather(pc1);await pc2.setRemoteDescription(pc1.localDescription);
          await pc2.setLocalDescription(await pc2.createAnswer());await gather(pc2);await pc1.setRemoteDescription(pc2.localDescription);
        },setMicrophoneEnabled(){window.micCalls++},async unpublishTrack(t){window.unpublished++;if(window.sender){pc1.removeTrack(window.sender);window.sender=null}}
      };
      window.controller=RelaxiaRoomAudio.create({allowed:()=>window.permitted,participant:()=>window.peer,source:'screen_share_audio'});
      controller.mount(document.getElementById('root'));
      window.rms=()=>{if(!window.analyser)return 0;const a=new Float32Array(analyser.fftSize);analyser.getFloatTimeDomainData(a);return Math.sqrt(a.reduce((a,x)=>a+x*x,0)/a.length)};
    }""")
    assert page.locator('input[type=file]').is_disabled()
    page.locator('input[type=checkbox]').check()
    page.locator('input[type=file]').set_input_files({'name':'synthetic-test.wav','mimeType':'audio/wav','buffer':tone.getvalue()})
    assert page.evaluate('published')==0
    page.get_by_role('button',name='تشغيل',exact=True).click()
    try: page.wait_for_function('published===1&&rms()>.02',timeout=12000)
    except Exception:
        print(page.evaluate('({published, rms:rms(), pc1:pc1.connectionState,pc2:pc2.connectionState,status:document.getElementById("root").innerText,track:window.sentTrack?.readyState})'));raise
    print('PASS explicit file selection then real decoded tone on '+('independent RTCPeerConnection receiver' if os.environ.get('ROOM_AUDIO_RTP')=='1' else 'separate WebAudio MediaStream track'))
    page.locator('input[type=range]').evaluate("(el)=>{el.value=0;el.dispatchEvent(new Event('input'))}")
    page.wait_for_function('rms()<.005',timeout=5000)
    print('PASS music volume zero silences separate audio track')
    page.locator('input[type=range]').evaluate("(el)=>{el.value=80;el.dispatchEvent(new Event('input'))}")
    page.wait_for_function('rms()>.02',timeout=5000)
    page.get_by_role('button',name='إيقاف مؤقت').click()
    page.wait_for_function('rms()<.005',timeout=5000)
    page.get_by_role('button',name='استئناف').click()
    page.wait_for_function('rms()>.02',timeout=5000)
    assert page.evaluate('published')==1 and page.evaluate('micCalls')==0
    print('PASS pause/resume without republishing or calling microphone APIs')
    page.evaluate('permitted=false;controller.stop()')
    page.wait_for_function('sentTrack.readyState==="ended"&&unpublished>=1',timeout=5000)
    assert page.locator('input[type=file]').is_disabled()
    print('PASS revoke/stop closes track and disables picker')
    page.evaluate('pc1.close();pc2.close()')
    browser.close()
