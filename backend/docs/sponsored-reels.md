# Sponsored reels and optional rewarded ads

The Android Railway app can now display first-party sponsor cards in the main reel feed. There is no ad SDK, external tracking pixel, autoplay interruption or balance write. The feature is hidden by default. Saved reels are not sponsored. A user may swipe past a sponsor or deliberately tap its link. Prefer a first-party CDN for optional creative images; do not embed tracking parameters or signed/private data.

`GET /api/ads/placements` is bearer authenticated. Its response is private and uncached. To test with a sample sponsor in an isolated environment, set the following server-only variables:

```
RELAXIA_SPONSORED_REELS_ENABLED=1
RELAXIA_SPONSOR_HTTPS_HOSTS=assets.example.com,sponsor.example.com
RELAXIA_SPONSORED_REELS_JSON=[{"id":"launch-sponsor","title":"اسم الراعي","description":"وصف الإعلان","image_url":"https://assets.example.com/creative.webp","landing_url":"https://sponsor.example.com/offer"}]
```

Review the actual sponsor and destination before enabling real campaigns; do not use the sample domains in production. Set `RELAXIA_SPONSORED_REELS_ENABLED=0` to disable. Verify that the first six organic reels scroll normally, the sponsor is clearly marked and skippable, swiping away doesn't resume an offscreen reel, opening a selected reel goes straight to it, and a malformed deployment configuration suppresses ads. Verify the app continues normally if placement fetching fails.

Rewarded playback deliberately remains disabled in the release APK. The explicit debug QA variant uses Google's sample rewarded unit and a non-production backend. The backend is also off by default; a separate attempt record holds confirmed promotional points, which are not spendable from the existing wallet. There is no redemption in this patch. No existing payment gateway is changed.

For the isolated signed-callback QA path, apply the new migration and set `RELAXIA_ADMOB_REWARDED_ENABLED=1`, `RELAXIA_ADMOB_REWARDED_UNIT` to the approved test unit, `RELAXIA_ADMOB_REWARD_AMOUNT=5` (or the matching provider value), and `RELAXIA_ADMOB_PUBLIC_KEYS_JSON` to the trusted AdMob verifier key set. The callback path is `/api/ads/rewarded/admob`, the configured reward item is `promo_coins`, and the Android SDK passes only the opaque attempt UUID as its custom data. Run the test suite with synthetic keys; no real ad impression is needed. This implementation consumes operator-supplied keys, so establish trusted key rotation and test a real AdMob SSV callback before any production rollout. Retain callback deduplication rows for the required retry period and avoid logging callback URLs in an externally visible destination.

Before enabling production viewing, get provider approval for the real distribution channel and content, configure consent and app/ad-unit setup, and define a useful personal-only redemption (for example, an approved cosmetic frame for the same user). Promotional points must not fund gifts, creator payouts, marketplace cash equivalents, withdrawals, transfers, or the existing wallet. Ship only after real callback, consent, mixed device, interrupted viewing, and rollout/rollback tests. Never substitute sample IDs for live credentials.
