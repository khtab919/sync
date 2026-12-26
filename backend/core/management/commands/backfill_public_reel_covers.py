"""Bounded, explicitly authorized backfill of missing *public free* reel covers.

No HTTP fetch, no request-path decode, no database migration. Default dry-run.
A generated cover becomes public only via the existing approved free Reel FK.
"""
import io
import subprocess
import tempfile
import uuid
from pathlib import Path

from django.core.files.base import ContentFile
from django.core.management.base import BaseCommand, CommandError
from django.db import transaction
from django.db.models import F
from PIL import Image, ImageOps, UnidentifiedImageError

from core.admin_security import blocked
from core.models import Reel, UploadedMedia

MAX_VIDEO = 20 * 1024 * 1024
MAX_COVER = 200_000


def candidates():
    return Reel.objects.filter(
        approved=True, active=True, owner_only=False, owner__is_active=True,
        price_cents=0,preview__isnull=True,media__isnull=False,
        media__owner_id=F('owner_id'),media__purpose='reel',media__mime='video/mp4',
        media__size__gt=0,media__size__lte=MAX_VIDEO,
    )


def actual_frame(media):
    """Decode a single frame from bounded, already-stored uploaded bytes only."""
    with tempfile.TemporaryDirectory(prefix='relaxia-reel-cover-') as d:
        source=Path(d)/'source.mp4'
        with media.file.open('rb') as src,source.open('wb') as dst:
            remaining=MAX_VIDEO
            while True:
                chunk=src.read(min(64*1024,remaining+1))
                if not chunk:break
                if len(chunk)>remaining:raise ValueError('source_limit')
                dst.write(chunk);remaining-=len(chunk)
        if not source.stat().st_size or source.stat().st_size!=media.size:
            raise ValueError('source_size')
        # Force the MP4 demuxer and block network protocols / external refs.
        # Prefer a real frame shortly after start, falling back to first frame
        # for very short videos without inventing any thumbnail.
        data=b''
        for offset in ('0.5','0'):
            result=subprocess.run([
                'ffmpeg','-nostdin','-v','error','-protocol_whitelist','file,pipe',
                '-f','mov','-enable_drefs','0','-use_absolute_path','0','-threads','1',
                '-ss',offset,'-i',str(source),'-map','0:v:0','-an','-sn','-dn',
                '-frames:v','1','-vf','scale=320:512:force_original_aspect_ratio=decrease:force_divisible_by=2,setsar=1',
                '-map_metadata','-1','-threads','1','-f','image2pipe','-vcodec','mjpeg','pipe:1',
            ],capture_output=True,timeout=12,check=True)
            if result.stdout:
                data=result.stdout
                break
        if not data or len(data)>2*1024*1024:raise ValueError('frame_unavailable')
        with Image.open(io.BytesIO(data)) as img:
            img.load()
            image=ImageOps.exif_transpose(img).convert('RGB')
            image.thumbnail((320,512),Image.Resampling.LANCZOS)
            out=io.BytesIO();image.save(out,format='JPEG',quality=72,optimize=True)
            payload=out.getvalue()
        if not payload or len(payload)>MAX_COVER:raise ValueError('cover_limit')
        return payload


def cover_one(reel_id, *, since=None):
    eligible=candidates()
    if since is not None:eligible=eligible.filter(created_at__gte=since)
    row=eligible.filter(pk=reel_id).select_related('owner','media').first()
    if not row or blocked(row.owner,'ban'):return 'skipped'
    try:
        jpeg=actual_frame(row.media)
    except (ValueError,OSError,UnidentifiedImageError,subprocess.SubprocessError):
        return 'failure'
    # Eligibility may change during encoding. Recheck under the existing reel
    # row lock before creating the derivative. Never import a cover from a URL.
    preview=None
    try:
        with transaction.atomic():
            fresh=eligible.filter(pk=reel_id,media_id=row.media_id).select_for_update(of=('self',)).select_related('owner').first()
            if not fresh or blocked(fresh.owner,'ban'):return 'skipped'
            preview=UploadedMedia(owner=fresh.owner,purpose='reel_cover',
                                  mime='image/jpeg',size=len(jpeg))
            preview.file.save(uuid.uuid4().hex+'.jpg',ContentFile(jpeg),save=False)
            preview.save()
            fresh.preview=preview
            fresh.save(update_fields=['preview'])
    except Exception:
        if preview and preview.file.name:
            preview.file.storage.delete(preview.file.name)
        raise
    return 'created'


class Command(BaseCommand):
    help='Dry-run or explicitly generate missing actual covers for eligible public free reels.'
    def add_arguments(self,parser):
        parser.add_argument('--apply',action='store_true',help='Explicitly write public free cover derivatives')
        parser.add_argument('--after-id',type=int,default=0)
        parser.add_argument('--limit',type=int,default=50)
    def handle(self,*args,**options):
        after,limit=options['after_id'],options['limit']
        if after<0 or not 1<=limit<=200:raise CommandError('after-id must be >=0 and limit 1..200')
        ids=list(candidates().filter(pk__gt=after).order_by('pk').values_list('pk',flat=True)[:limit])
        stats={'created':0,'skipped':0,'failure':0}
        if options['apply']:
            for pk in ids:stats[cover_one(pk)]+=1
        self.stdout.write('mode={} selected={} created={} skipped={} failures={} next_after_id={}'.format(
            'apply' if options['apply'] else 'dry-run',len(ids),stats['created'],stats['skipped'],stats['failure'],ids[-1] if ids else after))
