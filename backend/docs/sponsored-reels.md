# Sponsored reels and optional rewarded ads

The Android Railway app can now display first-party sponsor cards in the main reel feed. There is no ad SDK, external tracking pixel, autoplay interruption or balance write. The feature is hidden by default. Saved reels are not sponsored. A user may swipe past a sponsor or deliberately tap its link. Prefer a first-party CDN for optional creative images; do not embed tracking parameters or signed/private data.

`GET /api/ads/placements` is bearer authenticated. Its response is private and uncached. To test with a sample sponsor in an isolated environment, set the following server-only variables:

```
RELAXIA_SPONSORED_REELS_ENABLED=1
RELAXIA_SPONSOR_HTTPS_HOSTS=assets.example.com,sponsor.example.com
RELAXIA_SPONSORED_REELS_JSON=[{"id":"launch-sponsor","title":"اسم الراعي","description":"وصف الإعلان","image_url":"https://assets.example.com/creative.webp","landing_url":"https://sponsor.example.com/offer"}]
```

Review the actual sponsor and destination before enabling real campaigns; do not use the sample domains in production. Set `RELAXIA_SPONSORED_REELS_ENABLED=0` to disable. Verify that the first six organic reels scroll normally, the sponsor is clearly marked and skippable, swiping away doesn't resume an offscreen reel, opening a selected reel goes straight to it, and a malformed deployment configuration suppresses ads. Verify the app continues normally if placement fetching fails.

Rewarded playback deliberately remains disabled, independent of paid coins. Before enabling it, choose a provider approved for the actual distribution channel and content; configure consent and test inventory first. Show the benefit and a voluntary opt-in before playback. Accept verified provider completions server-to-server, bound to an expiring authenticated attempt; deduplicate provider event IDs and cap claims per account. Do not trust client completion claims. Credit a separate non-transferable balance that cannot fund gifts, creator payouts, marketplace cash equivalents, withdrawals, transfers, or the existing wallet. Ship only after testing duplicate, tampered, abandoned, and out-of-order completions and the off switch. None of this changes existing payment gateways.
