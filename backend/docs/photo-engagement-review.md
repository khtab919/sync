# Photo engagement review (source only)

Base: e7d1d135f7034a290ca16519a42b2face883dd70. No production database or files were touched.

- Additive migration 0051 creates PhotoLike with foreign keys and unique(user,post). No data
  migration, no counter backfill, no historical likes invented. Counts aggregate actual rows.
- Transaction locks the photo and idempotently sets/removes a caller-owned like. Self-like,
  inactive or owner-only posts, inactive owners, blocks/sanctions, and unopened paid originals
  are rejected. Existing settled access permits likes without charging or altering wallet.
- Visible comment count follows the actual existing comment visibility rules and counts
  all matching rows, not only the bounded first 100. Closed comments remain closed.
- Public photo share is HTTPS same-origin /s/photo/<id>, no signed media/grant token or
  caption, no preview or original in the landing. The authenticated app GET rechecks
  free, active, public, eligible content and bidirectional blocks each time. Paid
  photos, private photos and removed/blocked items cannot be opened by link. No share
  count: Android's share-sheet launch cannot confirm a completed send.
- Recorded reel count is unique active signed-in viewers with client-reported >=3 seconds,
  excluding owner/blocked; not audited impressions, payments, or XP. Paid preview_safe
  is true only for existing safe derivative, not a raw legacy paid cover.

## Release gate (review only)
1. Confirm exact integrated backend base and migration leaf; resolve parallel migration
   numbering before release. Run migration check and full PostgreSQL CI, including
   concurrent duplicate-request test. Synthetic SQLite tests are not PostgreSQL proof.
2. Obtain explicit production approval and verified backups of PostgreSQL and media,
   including restore rehearsal and downtime/rollback plan. Do not migrate production
   just to test this branch. Do not backfill historical likes or shares.
3. Apply additive table migration in staging first. Validate old app compatibility:
   older clients ignore new fields; newer clients gate controls on engagement_version.
   Validate free and paid visibility, authenticated share, counts and replay before
   deployment. Production activation is a separate operation.
4. Roll back by reverting server/client application code while retaining the additive
   table; new client hides actions once server no longer advertises engagement_version.
   Do not reverse-drop PhotoLike with real reactions unless explicitly approved after
   a verified backup. No deletion or mutation of existing accounts, links, balances, media,
   comments, likes on reels, or payment flows is required.
