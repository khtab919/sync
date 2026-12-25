# Native Android LiveKit transport spike (isolated review)

**Not a release, not routed into the app, not verified on a device.** Existing
WebView live rooms and existing private-call implementation are unchanged.
The adapter connects only if a future QA UI explicitly constructs it and passes
an already authorized, fresh room admission. No room is created or ended by the
adapter. No gifts, games, wallet, billing, recording, cross-room PK or user file
audio is implemented here. No production token was requested.

## Official source and compatibility

- SDK [client-sdk-android 2.32.0](https://github.com/livekit/client-sdk-android/releases/tag/v2.32.0),
  Apache-2.0, documented Maven artifact
  [io.livekit:livekit-android:2.32.0](https://github.com/livekit/client-sdk-android#installation).
  Tagged [version catalog](https://raw.githubusercontent.com/livekit/client-sdk-android/v2.32.0/gradle/libs.versions.toml)
  uses Kotlin 1.9.25, AGP 8.7.2, OkHttp 4.12 and WebRTC 150.7871.10.
  Relaxia uses Kotlin 2.2.10, AGP 9.1.1, compile 36.1, min 24; SDK min API 21.
  This is source-level compatibility evidence, **not** a dependency resolution
  or binary compatibility result. JNI 16 KiB alignment, ABI coverage, Kotlin
  metadata, resolved OkHttp/CameraX and universal APK size require CI/device QA.
- Official [Compose components 2.4.2](https://github.com/livekit/components-android)
  and [Android livestream example](https://github.com/livekit-examples/android-livestream)
  are valid references, but deliberately not packaged in this smallest slice:
  their separate versioning/dependency graph needs its own validation. The QA
  adapter renders actual SDK tracks with TextureViewRenderer and leaves
  Compose layout to the separate screen prototype.
- [Room API](https://docs.livekit.io/reference/client-sdk-android/livekit-android-sdk/io.livekit.android.room/-room/),
  [Room events](https://docs.livekit.io/reference/client-sdk-android/livekit-android-sdk/io.livekit.android.events/-room-event/),
  [ConnectOptions](https://docs.livekit.io/reference/client-sdk-android/livekit-android-sdk/io.livekit.android/-connect-options/),
  and [publication permissions](https://docs.livekit.io/reference/client-sdk-android/livekit-android-sdk/io.livekit.android.room.participant/-participant-permission/)
  describe the APIs used. JitPack is restricted to the pinned AudioSwitch
  module in opt-in builds only, matching the SDK's published catalog.

## Isolation and handshake

- Android source/dependency exists only in debug with
  `-PRELAXIA_NATIVE_LIVE_POC=true`; not in normal debug or any release.
  The manual-only compile workflow has no deployment, signing or upload.
- Backend `LAYALI_NATIVE_LIVE_POC=1` defaults OFF. On existing
  `POST /api/live/<room UUID>/room`, form `transport=native` and exact single-use
  admission `ticket` negotiate minimal JSON. Require the same authenticated
  bearer session digest as the ticket. Wrong/missing auth does not consume it.
  Flag OFF rejects before consumption, preserving WebView HTML flow.
  The existing `join_token`, `publishing`, room authorization, payment/admission
  and gateway checks are reused, not reimplemented. No new public endpoint.
  Native responses have no-store; token and signed authorization are not logged,
  stored, exposed to UI or sent to another origin. Before enabling on staging
  make the existing gateway compatible with Android SDK WebSocket handshake;
  explicit trusted WSS URL including path is required by the adapter.
- Native session has bounded HTTP and SDK connect/reconnect. One SDK Room with
  auto subscription but audio/video capture OFF. User must explicitly enable
  media after server grant, SDK grant and Android permission. No permission
  request is initiated by adapter. An approved viewer is not auto-promoted;
  changed grant requires fresh admission for additional publish permissions.
  Existing Django room events are polled read-only for authority. A revoked
  active source or lost session closes the QA connection. SDK signaling-ready
  and subscribed tracks are distinct from proof of actual decoded RTP; no
  fake status/quality. Server token and backend identity mapping remain canonical.
- QA only: foreground lifecycle disposal releases connection, captures and
  TextureViewRenderer before SDK room release. No background/minimized
  publication support in this POC. Preserve existing owner-end action as a
  separate explicit domain command. Do not mount native and WebView together.
  On fallback after ticket attempt, obtain a fresh admission via existing
  retry flow (the existing admission logic owns its idempotent paid reservation);
  do not reuse consumed ticket. Close all QA sessions before flag rollback.

## How to validate

1. Manually run compile-only workflow or
   `gradle :app:compileDebugKotlin :app:testDebugUnitTest --tests com.example.nativepoc.NativeLiveProtocolTest -PRELAXIA_NATIVE_LIVE_POC=true -PRELAXIA_UNSIGNED_BUILD=true -PLAYALI_API_URL=https://example.invalid --no-daemon`.
   Confirm NativeLiveTransport.class actually compiled (debug source-set wiring).
   Dependency insight should show exactly one native SDK version, no forced upgrades,
   and prove normal release has no SDK POC dependency or classes.
2. Run backend synthetic `core.test_native_live_poc` and full existing backend
   suite against isolated SQLite then PostgreSQL. Test one-use, exact bearer,
   legacy HTML, owner/viewer/approved seat and unchanged financial operations.
3. In **isolated staging only**, enable both gates. Test SDK 2.32.0 against the
   actual pinned LiveKit server (existing CI image 1.13.11), gateway authorization,
   token TTL, native/legacy interoperability, two physical Android devices,
   exact media source grants/role revoke, not-captured viewer, explicit host
   audio/video and inbound RTP/decoded frames, foreground+exit capture release,
   25s reconnect limit, revoked/expired token and stale admission.
4. Verify device camera/mic permission prompts, audio routing, CPU/memory/APK
   ABI sizes and 16 KiB page alignment, RTL/320dp accessibility, server logs
   sanitized, no media stored. Only then consider wiring a native route with
   explicit fallback. No production rollout or paid service is part of this review.

## Workspace incident

The exact comprehensive local commit `cf38977b6f0d7394fd7e63c1ee9628898e7f2351`
was visible and inspected before the cloud executor unexpectedly reset and erased
the shared working folder. The three source files modified by the spike were
recovered via authorized GitHub read-only access from the published ancestor
`b6d98bdbde5da8bb23bd2cb8ad196d7adaeb059a`. The generated local patch is checked
against those exact blobs; the separate apply script verifies ancestry and
unique anchors so it can be applied to a recovered descendant without blindly
overwriting it. The complete integrated cf38977 build was not available after
the reset; native artifact resolution, Android compilation, actual transport,
and runtime backend tests are not claimed.
