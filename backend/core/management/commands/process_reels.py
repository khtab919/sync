import hashlib
import json
import logging
import math
import os
from datetime import datetime, timezone
from pathlib import Path
import subprocess
import tempfile
import time
import uuid

from django.core.files import File
from django.core.management.base import BaseCommand
from django.db import transaction, close_old_connections
from django.db.models import Sum
from core.models import UploadSession, UploadChunk, UploadedMedia
from core.uploads import authorize_purpose
from core.views import User, ApiError

def compress(source, output, start, end):
    probe=subprocess.run(["ffprobe","-v","error","-protocol_whitelist","file,pipe","-f","mov",
        "-show_streams","-show_format","-of","json",str(source)],capture_output=True,timeout=15,check=True)
    data=json.loads(probe.stdout)
    video=next((v for v in data["streams"] if v["codec_type"]=="video"),None)
    duration=float(data["format"]["duration"])
    if not video or video["codec_name"] not in ("h264","hevc") or max(video["width"],video["height"])>3840 or not 0<duration<=600 or start>=duration or end>math.ceil(duration):
        raise ValueError("invalid_media")
    length=min(end or duration,duration)-start
    # Preserve the 18 MiB video budget and the existing 20 MiB hard output cap.
    # A short clip can afford Full HD; longer clips keep 720p rather than
    # spreading a low bitrate across more pixels. Never upscale the source.
    bitrate=min(3200000,int(18*1024*1024*8/length)-96000)
    short_edge=1080 if bitrate>=2800000 else 720
    long_edge=1920 if short_edge==1080 else 1280
    scale=(f"scale='min(iw,if(gte(iw,ih),{long_edge},{short_edge}))':"
           f"'min(ih,if(gte(iw,ih),{short_edge},{long_edge}))':"
           "force_original_aspect_ratio=decrease:force_divisible_by=2,fps=30")
    subprocess.run(["ffmpeg","-nostdin","-v","error","-protocol_whitelist","file,pipe","-f","mov","-threads","2",
        "-ss",str(start),"-i",str(source),"-t",str(length),"-map","0:v:0","-map","0:a:0?",
        "-map_metadata","-1","-vf",scale,
        "-c:v","libx264","-preset","veryfast","-threads","2","-pix_fmt","yuv420p","-b:v",str(bitrate),
        "-maxrate",str(bitrate),"-bufsize",str(2*bitrate),"-c:a","aac","-b:a","64k",
        "-movflags","+faststart",str(output)],timeout=900,check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
    if not 16<=output.stat().st_size<=20*1024*1024:raise ValueError("output_size")

def process_one():
    with transaction.atomic():
        session=UploadSession.objects.select_for_update(skip_locked=True).filter(processing="queued",media__isnull=True).order_by("created_at").first()
        if session is None:return False
        try:
            authorize_purpose(session.user,"reel")
            with tempfile.TemporaryDirectory() as directory:
                source=Path(directory)/"source.mp4"; output=Path(directory)/"ready.mp4"
                digest=hashlib.sha256()
                with source.open("wb") as f:
                    chunks=UploadChunk.objects.filter(session=session).order_by("offset").values_list("data",flat=True)
                    for chunk in chunks.iterator(chunk_size=4):f.write(chunk);digest.update(chunk)
                if source.stat().st_size!=session.size or digest.hexdigest()!=session.digest:raise ValueError("checksum")
                compress(source,output,session.clip_start,session.clip_end)
                User.objects.select_for_update().get(pk=session.user_id)
                used=UploadedMedia.objects.filter(owner_id=session.user_id).aggregate(total=Sum("size"))["total"] or 0
                size=output.stat().st_size
                if used+size>500*1024*1024:raise ValueError("storage_limit")
                media=UploadedMedia(owner_id=session.user_id,purpose="reel",mime="video/mp4",size=size)
                with output.open("rb") as src:media.file.save(uuid.uuid4().hex+".mp4",File(src),save=False)
                media.save();session.media=media;session.processing="done"
        except (OSError,ValueError,KeyError,ApiError,subprocess.SubprocessError):
            logging.getLogger(__name__).exception("Reel processing failed for upload %s",session.pk)
            session.processing="failed"
        session.save(update_fields=["media","processing"])
        UploadChunk.objects.filter(session=session).delete()
        return True

class AutomaticReelCovers:
    """One low-priority cover at a time in the existing supervised worker.

    Missing preview FKs are the durable work queue. A deployment UTC cutoff
    keeps historical content out of automatic processing; old rows remain an
    explicit separate dry-run/backfill. Failed items are retried on a paced
    subsequent sweep, not a tight loop, and a restart safely resumes missing
    eligible rows. No request handler runs FFmpeg.
    """
    INTERVAL=10
    SWEEP_PAUSE=120

    def __init__(self,since):
        self.since=since
        self.after_id=0
        self.next_due=0

    @classmethod
    def from_env(cls):
        raw=os.environ.get('RELAXIA_AUTO_REEL_COVERS_FROM','').strip()
        if not raw:return cls(None)
        try:
            since=datetime.strptime(raw,'%Y-%m-%dT%H:%M:%SZ').replace(tzinfo=timezone.utc)
        except ValueError:
            # Fail closed. Never echo config values or publication data.
            logging.getLogger(__name__).warning('Automatic reel covers disabled: invalid UTC cutoff')
            return cls(None)
        return cls(since)

    def tick(self,now=None):
        if self.since is None:return 'disabled'
        now=time.monotonic() if now is None else now
        if now<self.next_due:return 'waiting'
        self.next_due=now+self.INTERVAL
        from .backfill_public_reel_covers import candidates,cover_one
        try:
            pk=candidates().filter(created_at__gte=self.since,pk__gt=self.after_id).order_by('pk').values_list('pk',flat=True).first()
            if pk is None:
                self.after_id=0
                self.next_due=now+self.SWEEP_PAUSE
                return 'idle'
            self.after_id=pk
            # Same pre/post eligibility, bounded local decode and row lock as
            # manual command. Existing intentional cover is never replaced.
            result=cover_one(pk,since=self.since)
            if result=='failure':
                logging.getLogger(__name__).warning('Automatic reel cover deferred; bounded retry on next sweep')
            return result
        except Exception:
            # An isolated transient storage/DB failure must not take down the
            # shared media worker or the supervised API. Bound retries and log
            # no private media references, paths, IDs or account information.
            logging.getLogger(__name__).warning('Automatic reel cover deferred due to transient worker error')
            self.next_due=now+self.SWEEP_PAUSE
            return 'failure'


class Command(BaseCommand):
    def add_arguments(self,parser):
        parser.add_argument("--loop",action="store_true")
    def handle(self,*args,**options):
        covers=AutomaticReelCovers.from_env() if options["loop"] else None
        while True:
            handled=process_one()
            if not options["loop"]:return
            close_old_connections()
            covers.tick()
            close_old_connections()
            if not handled:time.sleep(2)
