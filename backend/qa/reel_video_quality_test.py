"""Encode only generated test patterns. Run from the repository root."""
import json
import os
import pathlib
import resource
import subprocess
import sys
import tempfile
import time

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
os.environ.setdefault("DJANGO_SETTINGS_MODULE", "config.settings")
import django
django.setup()
from core.management.commands.process_reels import compress

def cpu_seconds():
    usage = resource.getrusage(resource.RUSAGE_CHILDREN)
    return usage.ru_utime + usage.ru_stime

def run():
    with tempfile.TemporaryDirectory() as td:
        for width,height,duration,expected in [
            (320,240,2,(320,240)), (1920,1080,3,(1920,1080)),
            (1080,1920,3,(1080,1920)), (1080,1920,60,(720,1280)),
        ]:
            source=pathlib.Path(td)/'source.mp4'
            output=pathlib.Path(td)/'output.mp4'
            subprocess.run(['ffmpeg','-nostdin','-v','error','-f','lavfi','-i',
                f'testsrc2=size={width}x{height}:rate=10','-t',str(duration),
                '-c:v','libx264','-preset','ultrafast','-threads','2',
                '-pix_fmt','yuv420p',str(source)],check=True,timeout=120)
            started=time.monotonic()
            cpu=cpu_seconds()
            compress(source,output,0,0)
            elapsed=time.monotonic()-started
            used=cpu_seconds()-cpu
            data=json.loads(subprocess.check_output(['ffprobe','-v','error',
                '-select_streams','v:0','-show_entries',
                'stream=width,height,codec_name,avg_frame_rate,bit_rate',
                '-of','json',str(output)],timeout=15))['streams'][0]
            assert (data['width'],data['height'])==expected,data
            assert data['codec_name']=='h264' and data['avg_frame_rate']=='30/1',data
            assert 16<=output.stat().st_size<=20*1024*1024
            print('PASS synthetic video',width,height,duration,data,
                'bytes',output.stat().st_size,'wall_s',round(elapsed,2),'cpu_s',round(used,2),flush=True)
            source.unlink()
            output.unlink()

if __name__=='__main__':
    run()
