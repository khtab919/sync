"""Opt-in server-side guard for public content. No private messages or payment receipts."""
import base64
import io
import json
import logging
import math
import os
import subprocess
import tempfile
from pathlib import Path
from urllib.error import URLError
from urllib.request import Request, build_opener, HTTPRedirectHandler

from PIL import Image

LOG = logging.getLogger("relaxia.moderation")
MODEL = "omni-moderation-latest"
URL = "https://api.openai.com/v1/moderations"
BLOCK_CATEGORIES = ("sexual", "sexual/minors", "harassment/threatening",
                   "hate", "hate/threatening", "violence/graphic", "illicit/violent")
MAX_MEDIA = 20 * 1024 * 1024


class ModerationUnavailable(Exception):
    pass


class ModerationBlocked(Exception):
    pass


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


def enabled():
    return os.environ.get("RELAXIA_AI_MODERATION_ENABLED") == "1"


def classify(parts):
    """Only fixed OpenAI endpoint; never accept client-requested URLs or keys."""
    key = os.environ.get("OPENAI_API_KEY", "").strip()
    if not key:
        raise ModerationUnavailable()
    body = json.dumps({"model": MODEL, "input": parts}).encode("utf-8")
    request = Request(URL, data=body, headers={"Authorization": "Bearer " + key,
                                              "Content-Type": "application/json"})
    try:
        with build_opener(NoRedirect()).open(request, timeout=12) as response:
            raw = response.read(262145)
        if len(raw) > 262144:
            raise ValueError()
        result = json.loads(raw)["results"]
        if not isinstance(result, list) or not result:
            raise ValueError()
        blocked = set()
        for item in result:
            categories = item["categories"]
            if not isinstance(categories, dict) or type(item["flagged"]) is not bool:
                raise ValueError()
            if not all(type(categories.get(c)) is bool for c in BLOCK_CATEGORIES):
                raise ValueError()
            blocked.update(c for c in BLOCK_CATEGORIES if categories[c])
            # Hold any other provider-flagged harmful material as well.
            if item["flagged"] and not any(categories.get(c) for c in BLOCK_CATEGORIES):
                blocked.add("other_flag")
        return sorted(blocked)
    except (URLError, OSError, TimeoutError, ValueError, KeyError, TypeError) as exc:
        raise ModerationUnavailable() from exc


def image_part(raw):
    try:
        with Image.open(io.BytesIO(raw)) as image:
            if image.width * image.height > 25000000:
                raise ValueError()
            image.thumbnail((768, 768))
            output = io.BytesIO()
            image.convert("RGB").save(output, "JPEG", quality=75)
    except (OSError, ValueError, Image.DecompressionBombError) as exc:
        raise ModerationUnavailable() from exc
    return {"type": "image_url", "image_url": {
        "url": "data:image/jpeg;base64," + base64.b64encode(output.getvalue()).decode("ascii")}}


def frames(raw):
    """Bounded, distributed sample of up to six frames; not full video coverage."""
    if len(raw) > MAX_MEDIA:
        raise ModerationUnavailable()
    try:
        with tempfile.TemporaryDirectory(prefix="relaxia-moderation-") as directory:
            video = Path(directory) / "clip.mp4"
            video.write_bytes(raw)
            probe = subprocess.run(["ffprobe", "-v", "error", "-protocol_whitelist", "file,pipe",
                                    "-f", "mov", "-show_entries", "format=duration", "-of", "json", str(video)],
                                   capture_output=True, check=True, timeout=8)
            duration = float(json.loads(probe.stdout)["format"]["duration"])
            if not math.isfinite(duration) or not 0 < duration <= 600:
                raise ValueError()
            count = min(6, max(1, math.ceil(duration / 2)))
            # Sample near both ends and intermediate points.
            for i in range(count):
                moment = duration * (i + 0.25) / count
                jpg = subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-protocol_whitelist", "file,pipe",
                                      "-f", "mov", "-threads", "1", "-ss", str(moment), "-i", str(video),
                                      "-map", "0:v:0", "-frames:v", "1", "-vf",
                                      "scale=768:768:force_original_aspect_ratio=decrease",
                                      "-threads", "1", "-f", "image2pipe", "-vcodec", "mjpeg", "pipe:1"],
                                     capture_output=True, check=True, timeout=5).stdout
                if not jpg or len(jpg) > 2 * 1024 * 1024:
                    raise ValueError()
                yield image_part(jpg)
    except (OSError, ValueError, KeyError, subprocess.SubprocessError) as exc:
        raise ModerationUnavailable() from exc


def media_parts(media):
    if media.purpose not in ("avatar", "offer", "paid_photo", "reel"):
        raise ModerationUnavailable()
    try:
        with media.file.open("rb") as source:
            raw = source.read(MAX_MEDIA + 1)
        if not raw or len(raw) > MAX_MEDIA:
            raise ValueError()
    except (OSError, ValueError) as exc:
        raise ModerationUnavailable() from exc
    if media.mime == "image/jpeg":
        return [image_part(raw)]
    if media.mime == "video/mp4" and media.purpose == "reel":
        return list(frames(raw))
    raise ModerationUnavailable()


def require_allowed(*, actor, surface, texts=(), media=(), external_media=False):
    """Fail closed on publication when configured; no raw content or keys in logs.

    This is a new-content gate, not a forensic CSAM classifier. Never call it
    for known/suspected CSAM (reports/security escalation must use a restricted
    human-review workflow or an approved dedicated child-safety classifier).
    """
    if not enabled():
        return
    from .views import ApiError
    try:
        if external_media:
            # No remote fetch (SSRF) and no bypass via unchecked external images.
            raise ApiError("moderation_upload_required", 422)
        strings = [v.strip() for v in texts if isinstance(v, str) and v.strip()]
        if strings:
            flags = classify([{"type": "text", "text": "\n".join(strings)}])
            if flags:
                raise ModerationBlocked(",".join(flags))
        parts = []
        for item in media:
            if item is not None:
                parts.extend(media_parts(item))
        if parts:
            flags = classify(parts)
            if flags:
                raise ModerationBlocked(",".join(flags))
    except ModerationBlocked as exc:
        LOG.info("publication held actor=%s surface=%s reason=%s", actor.pk, surface, str(exc))
        raise ApiError("content_policy_rejected", 422) from None
    except ModerationUnavailable:
        LOG.warning("publication deferred surface=%s", surface)
        raise ApiError("content_review_unavailable", 503) from None
