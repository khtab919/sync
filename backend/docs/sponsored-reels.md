# Relaxia ad placements

Existing first-party sponsor cards are separate, disabled by default, and use only explicitly allow-listed HTTPS destinations. The app does not request network ads for saved, direct, or selected reels. A loaded native AdMob card takes a normal swipe between every six organic reels, without blocking content when no ad is ready. Rewarded ads are optional and award one personal promotional point after a signed, deduplicated server callback; they never credit the paid wallet and cannot be withdrawn, transferred or gifted.

## Selected publisher (review build only)

Publisher: `pub-4967618709234736` · app: `ca-app-pub-4967618709234736~8270296586`. The Android application ID remains `com.aistudio.layalilounge.x9m4kp`. Release only accepts the corresponding exact unit IDs offered by the production API. Google test units are available only in an opt-in debug build (`-PRELAXIA_ADMOB_QA=true`) against a nonproduction backend, after it offers the configured placement. That debug rewarded flow never invokes the rewards endpoint or grants points. Google's UMP state must allow requests; for production, configure and check the appropriate privacy messages before enabling ad traffic.

Keep these switches unset (or disabled) until Google approves the publisher and app, privacy setup is complete, placement content is safe for Google ads, and test-device verification passes:
- `RELAXIA_ADMOB_NATIVE_ENABLED=1`, `RELAXIA_ADMOB_NATIVE_UNIT=ca-app-pub-4967618709234736/9709848254`.
- `RELAXIA_ADMOB_REWARDED_ENABLED=1`, `RELAXIA_ADMOB_REWARDED_UNIT=ca-app-pub-4967618709234736/3529426596`, `RELAXIA_ADMOB_REWARD_AMOUNT=1`, `RELAXIA_ADMOB_PUBLIC_KEYS_JSON` (trusted Google keys, with rotation). Reward item in the console is literally `نقطة ترويجية`; the in-app response token `promo_coins` is a legacy schema key only.

For controlled end-to-end SSV validation, configure the callback to `https://relaxia-mobile-production.up.railway.app/api/ads/rewarded/admob` only after this code is safely deployed to the matching backend (use the isolated staging callback first). The Android SDK supplies only an opaque attempt UUID. Do not let client callbacks grant points. Keep provider event deduplication and never expose callback query strings in public logs.

`public/app-ads.txt` contains the selected publisher's direct seller record. Deploy only that text file to the root of the developer domain listed in the supported app store, without replacing the current Firebase landing page. This review branch does not publish hosting or link a store.
