# Relaxia 11.7.45 — safety and payment review

**Review branches only; never enable forced updates before install/upgrade validation.**
Backend is based on the Railway-connected live-video-network branch, and Android on the
11.7.43 native source. Android candidate uses versionCode 86, package unchanged.

## Server-side configuration, initially OFF

- RELAXIA_AI_MODERATION_ENABLED=1 and OPENAI_API_KEY (server secret). The default
  is OFF. New public names/bios, local avatars, service text/images, reels and their
  selected covers, paid-photo content, edited captions, public comments, live
  titles and comments are screened. Provider failure blocks new publication.
  An API rejection is not a permanent account ban. Only identifiers/category
  codes are logged; do not send known/suspected CSAM to the general moderation model.
  Existing publications are not scanned retroactively; human review/appeals and
  approved child-safety detection/reporting need a separate protected workflow.
- Video: FFmpeg samples up to six images, not full video or audio. Test with
  synthetic media first; evaluate thresholds and false positives before rollout.
- Optional worker: install requirements-live-moderation.txt in a separate
  supervised service; RELAXIA_AI_LIVE_ENABLED=1, LIVEKIT_MODERATION_URL (trusted
  internal websocket), RELAXIA_AI_LIVE_ROOM_LIMIT=3. Requires access to the same
  Django DB and LiveKit server. Public unlocked free video rooms only. The
  first pilot logs alerts; RELAXIA_AI_LIVE_AUTO_CLOSE=1 may close a room after
  two consecutive sexual flags using existing backend refund/cleanup. No frames
  saved. Do not enable until SDK and actual SFU connection are tested, host
  disclosure/policy and human appeals are published, and capacity/rate limits
  are verified. Private calls, paid/locked video, voice and audio are excluded.
- RELAXIA_FOLLOW_APPROVAL_ENABLED=1. Existing Follow rows remain intact;
  new requests do not grant follower access. Accept/decline scoped to recipient.
- RELAXIA_PAYMENT_ADMIN_CONFIG_ENABLED=1, RELAXIA_PAYMENT_VAULT_KEY (a securely
  generated unique Fernet key; back it up securely separate from DB).
  Only the authenticated owner with password confirmation can add Stripe and
  NOWPayments deposit credentials or disable creation. Credentials are encrypted
  at rest, never returned. Existing env credentials remain fallback for unconfigured
  providers. Disabling new payments preserves webhook verification. Rotation of an
  enabled account or one with transaction history requires reconciliation; never
  replace a live merchant account without migrating outstanding invoices/refunds.
  Automated payouts retain separate environment-only login credentials. No new
  arbitrary provider can safely be supported without its own signed-webhook adapter.
  Stripe's hosted checkout does not expose card details to Relaxia. USDT uses the
  existing provider-issued native TRC20 route. Keep reconciliation and idempotency.
- RELAXIA_MIN_ANDROID_VERSION_CODE=86, RELAXIA_ANDROID_UPDATE_URL=<verified HTTPS
  signed download>, RELAXIA_ANDROID_FORCE_UPDATE=1 ONLY after staged upgrade test.
  Legacy Android entry points return HTTP 426 when missing/old version; web media
  sessions, callbacks, payment reconciliation and logout remain functional.
  Version header is compatibility metadata, not a security boundary.

## Rollout order
1. Back up DB/media; apply migrations 0054/0055 in isolated staging and run full
   backend and Android CI. Test real synthetic browser/Android WebRTC sessions
   and payment sandbox reconciliation; do not use real customer data.
2. Verify Android manifest/package, versionCode, original signer SHA-256 and install
   on a device with an older Relaxia installation, data intact. Test permissions,
   Arabic layout and notification list. Check logo on low-end devices.
3. Publish only that signed APK to verified Firebase site. Confirm public HTTPS
   download, checksum, install and rollback path.
4. Configure moderation key and vault key through secret manager; enable public
   moderation/follow requests only after policy and tests. Do not put either key in
   source, APK, or chat. Owner adds verified payment keys via admin panel.
5. Enable forced update only after independently verifying the new download and
   compatibility. Roll back via RELAXIA_ANDROID_FORCE_UPDATE=0.
6. Pilot live frames and worker monitoring separately before broad rollout.

## Sources
- https://developers.openai.com/api/docs/guides/moderation
- https://github.com/livekit/egress
- https://docs.livekit.io/reference/python/livekit/rtc/video_stream.html
- https://github.com/androidx/media
- https://ffmpeg.org/
