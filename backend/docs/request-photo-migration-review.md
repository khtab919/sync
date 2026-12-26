# Request and photo engagement combined migration (review only)

Exact production-shaped source parent: aba244430da4b53e4a8a24044420df66487bdbbd.
Preserve deployed fail-closed FCM pilot, credentials, call state and missed-call
expiry; only suppress pending-message delivery in its existing validation gate.
Its core migration leaf is 0050_merge_publication. The two additive migrations
0051_message_requests and 0051_photo_like share that parent; the empty
0052_merge_message_photo_engagement records both as prerequisites. This adds two
tables and their constraints/indexes; no data backfill or existing table rewrite.

- RELAXIA_MESSAGE_REQUESTS_ENABLED=0 by default; no new requests are created
  unless explicitly enabled. Once accepted request records exist, disabling new
  request creation retains existing request states and suppression rules.
- RELAXIA_PHOTO_ENGAGEMENT_ENABLED=0 by default; no new like mutations,
  no fake unavailable counts, no new photo sharing URL or deep-link detail.
  Existing comments / paid photos, payments, unlocks and media grants retain
  their authorization. Enabled photo likes remain idempotent; signed-in
  watch counts are real recorded >=3 s observations, not impressions or revenue.
- Each feature can be enabled separately only after verified database and media
  backups, a successful isolated restore, exact migration plan and explicit
  owner approval. Never reverse-drop these tables once real records exist.
- For a compatible rollback, disable new feature entry points while retaining
  records and use a reviewed forward fix (never restore an old database over
  fresh financial transactions or revert the additive migration by dropping tables).
- Existing mobile 11.7.36 capability checks remain backward compatible.
  Old clients can see pending conversations through legacy listing, but receive
  no request-notification push and cannot evade the actual server lifetime cap.
