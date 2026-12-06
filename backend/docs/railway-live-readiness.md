# Relaxia-Mobile · Railway media readiness

The Android build targets **Relaxia-Mobile**, the Django service, not the other
Railway API. An HTTP 200 from /health/ proves API reachability, not media
availability. /api/live returns a separate status to authenticated clients:

- live_not_configured: the live feature flag or LiveKit credentials are missing.
- live_server_unavailable: the control-plane request to LiveKit failed.
- available: true: LiveKit control plane answered; a device-to-device media test
  is still required.

## Before enabling

1. Identify the approved LiveKit service with working public Secure WebSocket
   signaling and WebRTC media. Do not point the client to Railway's Django URL
   as a substitute for a media server.
2. In the **Relaxia-Mobile** environment, set LIVEKIT_INTERNAL_URL to the
   trusted HTTP(S) LiveKit API endpoint, LIVEKIT_PUBLIC_URL to the authorized
   WSS signaling endpoint, and add LIVEKIT_API_KEY and LIVEKIT_API_SECRET as
   secrets. Never put the secret in Git, Android resources, or chat.
3. Preserve the app's role checks, LiveKit token grants, and signaling controls.
   For the self-hosted destination, the existing Caddy gateway uses
   /api/live/authorize. Validate authorization and role changes with the chosen
   provider before switching production.
4. Once the provider is verified, set LAYALI_LIVE_ENABLED=1. The Railway
   startup script then supervises the live reconciliation loop with the API
   and reels worker. No migration or payment config change is part of this fix.

## Release checks

- On two real devices and different networks, host audio, join as listener,
  mute the host, verify discovery stays active, then verify audience and audio.
- Repeat with video and check audio/camera toggles independently; verify
  comments and the control dock do not overlap on a compact screen.
- If the first admission fails after creation, return to the lobby and resume
  the same room as its host. A viewer must never receive the host recovery ID.
- Exercise a real reel upload in the test environment, wait for processing
  completion, reopen the confirmed post, and check full-screen playback.
- Do not mark production fixed until the deployed Android update passes
  these checks with the intended media provider. The release APK also needs
  the existing Android signature to install over the previous version.
