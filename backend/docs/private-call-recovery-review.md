# Recreated private-call reliability review (not a release)

The original comprehensive local review/patch was erased during the cloud reset.
This is a **recreated, independent patch** against published signed-source
ancestor b6d98bdbde5da8bb23bd2cb8ad196d7adaeb059a. Six exact source blobs were
retrieved through authorized read-only GitHub access and verified by blob ID.
It is not asserted byte-identical to the lost patch.

Private calls still use existing authenticated two-party WebRTC/TURN signaling.
No new service, role, contact, billing, booking or financial operation. Existing
audio/video chat buttons choose the mode directly. Ringing never automatically
captures mic/camera; after explicit callee acceptance the foreground Android
waiting screen obtains permission once (or explicitly retries) and requests a
one-use WebView ticket. No duplicate native status loop once ticket issued.
Call status/peer identity uses canonical server entitled avatar/frame, scoped
to the authenticated two parties; optional shared frame renderer from the
separate frames review is loaded from same origin. Native speaker route is
verified from Android; no forced loudspeaker.

The media page polls authoritative signaling and never displays connected or
starts its timer on ICE alone; inbound audio RTP must progress. Retries cache
the answer and advance consumed event cursor to avoid replaying it after lost
network delivery. Exact ICE retransmits are idempotent. Initial and recovery
waits are bounded with explicit retry, stale quality cleared. Camera off and
background stop the real video capture and detach sender; mic remains separate,
and terminal state releases tracks/peer. Existing real TURN smoke now requires
inbound media proof and camera release. UI changes are limited to call-specific
waiting/terminal and responsive control/status surfaces; no live-room template
or Native LiveKit route/dependency is introduced.

## Test manifest

- Syntax: Python AST for calling/recovery tests; Node syntax check extracted
  template script and browser tests.
- Browser local: `backend/qa/private_call_recovery_browser.cjs` uses actual
  generated local browser tracks with mock signaling and inbound stats; checks
  ringing no capture, ICE alone not connected, inbound proof, mic/camera
  controls, background release, reconnect revision, terminal cleanup, idempotent
  lost answer. 320x480. This is not TURN transport.
- Backend: `core.tests.InternalCallingTests core.tests.RecoverySignalingTests
  core.test_private_call_recovery` (synthetic in-memory database).
- Android: `gradle testDebugUnitTest --tests com.example.ui.screens.PrivateCallRecoveryTest
  -PRELAXIA_UNSIGNED_BUILD=true` (Android SDK unavailable in recovered executor;
  compile, Android permission/speaker routing and 320dp physical QA still pending).
- Real TURN: existing `backend/qa/webrtc_smoke.cjs` in backend CI only
  (Docker/TURN and actual two-phone tests not run locally). Require staging
  two-party incoming/outgoing acceptance/rejection, network interruption,
  privacy routes and actual remote audio/video before release.

No production deployment, signing, actual phone call or user data change.
