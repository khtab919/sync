"""Optional trusted LiveKit video sample worker; NO client frames, audio or recording.

Run one supervised instance separately, with requirements-live-moderation.txt.
Only unlocked, free public video rooms are monitored in this first pilot.
"""
import asyncio
import io
import logging
import os
import time

from asgiref.sync import sync_to_async
from django.core.management.base import BaseCommand, CommandError
from django.db import close_old_connections
from PIL import Image

from core import ai_moderation
from core.live import LIVE, close, jwt_token, room_name
from core.models import LiveBroadcast

LOG = logging.getLogger("relaxia.moderation.live")


@sync_to_async
def available_rooms():
    close_old_connections()
    try:
        return list(LiveBroadcast.objects.filter(status__in=LIVE, mode="video",
            private=False, invite_only=False, password_hash="").order_by("created_at").values_list("id", flat=True))
    finally:
        close_old_connections()


@sync_to_async
def room_credentials(pk):
    close_old_connections()
    try:
        row = LiveBroadcast.objects.filter(pk=pk,status__in=LIVE,mode="video",
            private=False, invite_only=False,password_hash="").first()
        if not row:
            return None
        return jwt_token({"roomJoin": True, "room": room_name(row), "canSubscribe": True,
            "canPublish": False, "canPublishData": False, "hidden": True},
            identity="moderation-"+str(pk), ttl=120)
    finally:
        close_old_connections()


@sync_to_async
def shut_down(pk):
    close_old_connections()
    try:
        row=LiveBroadcast.objects.filter(pk=pk,status__in=LIVE,mode="video",
            private=False,invite_only=False,password_hash="").first()
        if row:
            close(row,"تم إيقاف البث بسبب مخالفة متكررة لسياسة المحتوى",failed=True)
    finally:
        close_old_connections()


class Budget:
    def __init__(self):
        self.lock=asyncio.Lock()
        self.next=0.0

    async def claim(self):
        # Global process cap: at most one moderation request each second;
        # do not queue stale frames when there is a backlog.
        async with self.lock:
            now=time.monotonic()
            if now<self.next:return False
            self.next=now+1.0
            return True


async def inspect_track(rtc, track, pk, stop, budget):
    stream=rtc.VideoStream(track,capacity=1,format=rtc.VideoBufferType.RGBA)
    next_due=0.0
    consecutive=0
    try:
        async for event in stream:
            if stop.is_set():break
            now=time.monotonic()
            if now<next_due:continue
            next_due=now+15.0
            if not await budget.claim():continue
            frame=event.frame
            if frame.width*frame.height>8294400:continue
            image=Image.frombytes("RGBA",(frame.width,frame.height),bytes(frame.data))
            image.thumbnail((640,640))
            buffer=io.BytesIO()
            image.convert("RGB").save(buffer,"JPEG",quality=72)
            # Do not persist frames; no customer IDs or content in logs.
            try:
                flags=await asyncio.to_thread(ai_moderation.classify,[ai_moderation.image_part(buffer.getvalue())])
            except ai_moderation.ModerationUnavailable:
                consecutive=0
                LOG.warning("live moderation unavailable")
                continue
            if "sexual" in flags or "sexual/minors" in flags:
                consecutive+=1
                LOG.warning("public video moderation alert room=%s repeated=%s",pk,consecutive)
                if consecutive>=2 and os.environ.get("RELAXIA_AI_LIVE_AUTO_CLOSE")=="1":
                    await shut_down(pk)
                    stop.set()
                    return
            else:
                consecutive=0
    finally:
        await stream.aclose()


async def watch(rtc,pk,budget,url):
    token=await room_credentials(pk)
    if token is None:return
    room=rtc.Room()
    stop=asyncio.Event()
    tasks={}
    def subscribe(publication, participant):
        if publication.kind==rtc.TrackKind.KIND_VIDEO:
            publication.set_subscribed(True)
    @room.on("track_published")
    def on_published(publication,participant):
        subscribe(publication,participant)
    @room.on("track_subscribed")
    def on_subscribed(track,publication,participant):
        if track.kind==rtc.TrackKind.KIND_VIDEO:
            tasks[publication.sid]=asyncio.create_task(inspect_track(rtc,track,pk,stop,budget))
    @room.on("track_unsubscribed")
    def on_unsubscribed(track,publication,participant):
        task=tasks.pop(publication.sid,None)
        if task:task.cancel()
    @room.on("disconnected")
    def on_disconnected(*_):stop.set()
    try:
        await asyncio.wait_for(room.connect(url,token,options=rtc.RoomOptions(auto_subscribe=False)),20)
        for participant in room.remote_participants.values():
            for publication in participant.track_publications.values():subscribe(publication,participant)
        for _ in range(240): # refresh room eligibility & tokens on each bounded session
            if stop.is_set():break
            await asyncio.sleep(5)
            if await room_credentials(pk) is None:break
    except asyncio.CancelledError:
        raise
    except Exception:
        LOG.warning("live moderation room connection deferred")
    finally:
        stop.set()
        for task in tasks.values():task.cancel()
        await asyncio.gather(*tasks.values(),return_exceptions=True)
        await room.disconnect()


async def loop(rtc,url,limit):
    budget=Budget()
    tasks={}
    try:
        while True:
            active=await available_rooms()
            eligible=set(active[:limit])
            for key,task in list(tasks.items()):
                if key not in eligible or task.done():
                    if not task.done():task.cancel()
                    await asyncio.gather(task,return_exceptions=True)
                    tasks.pop(key)
            for key in eligible:
                if key not in tasks:tasks[key]=asyncio.create_task(watch(rtc,key,budget,url))
            await asyncio.sleep(10)
    finally:
        for task in tasks.values():task.cancel()
        await asyncio.gather(*tasks.values(),return_exceptions=True)


class Command(BaseCommand):
    help="Pilot: trust-server video moderation of public unlocked free rooms."

    def handle(self,*args,**options):
        if not ai_moderation.enabled() or os.environ.get("RELAXIA_AI_LIVE_ENABLED")!="1":
            raise CommandError("Live AI pilot is disabled.")
        if not os.environ.get("OPENAI_API_KEY"):
            raise CommandError("Moderation credentials are not configured.")
        url=os.environ.get("LIVEKIT_MODERATION_URL", "").strip()
        if not url.startswith(("ws://","wss://")):
            raise CommandError("Configure an internal trusted LiveKit websocket URL.")
        try:
            from livekit import rtc
        except ImportError as exc:
            raise CommandError("Install requirements-live-moderation.txt") from exc
        try:limit=max(1,min(10,int(os.environ.get("RELAXIA_AI_LIVE_ROOM_LIMIT","3"))))
        except ValueError:raise CommandError("Invalid moderation room limit")
        asyncio.run(loop(rtc,url,limit))
