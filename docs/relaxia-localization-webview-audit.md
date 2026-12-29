# Relaxia localization review: remaining server-owned live/call WebView strings

This is an engineering inventory, not a production deployment or a claim of full translation. Native Android UI changes are on the isolated localization review branch. The current production backend source inspected was `b01751890db71f36800b4b1d4fe640f223029be6`. Counts below are lines containing Arabic characters (not distinct UI translation keys). No backend source has been changed.

| File | Arabic-bearing lines | Remaining user-facing surfaces |
|---|---:|---|
| `backend/core/templates/core/live_room.html` | 36 | Stream title, header/profile/follow, entry/exit, microphone/audio, room controls, gift goals, comments and viewer labels. |
| `backend/core/templates/core/call_room.html` | 27 | Speaker, switch camera, end call, audio setup, confirmation and connection/permission status. |
| `backend/core/static/core/live-stage.js` | 163 | Room/music setup, connection/recovery errors, live host/guest controls, chat, gifts, menus and moderation entry points. |
| `backend/core/static/core/live-media.js` | 0 | No Arabic-bearing lines found in inspected version; retain media protocol behavior. |
| `backend/core/static/core/room-audio.js` | 30 | Rights confirmation, music picker, title/metadata, playback controls and supported-file validation. |
| `backend/core/static/core/room-moderation-ui.js` | 61 | Participant list, room privacy and host settings, comment and gift toggles, moderation confirmations/errors. |
| `backend/core/static/core/gift-cinema.js` | 3 | Gift preview accessibility, sender/recipient captions. |

## Required server-side approach

1. Pass only a supported locale code (`ar`, `en`, `tr`, `de`) from the authenticated native room/call route, or use a server-controlled user language setting. No auth token, media URL, room identifier, account permissions, pricing, or data payload should be reinterpreted as a localized label.
2. Render static Django template labels, tooltips and accessible labels from the server translation catalog. Use locale-aware plural and number formatting for counters, durations and amounts. Preserve message bodies, titles and user display names verbatim.
3. Export an approved, static locale dictionary for JavaScript and translate display text only. Keep DOM IDs, role names, action names, API responses, LiveKit track state and permission checks stable.
4. Separate state logic from display text before changing labels: the call page currently branches on Arabic words in a displayed status string (for example `message.includes('اتصال')`); use explicit state enums instead. The Android live recovery also checks Arabic error words; retain stable internal states and translate only at display boundaries.
5. Verify all four locales with real WebView entry points in a test room and a synthetic private call: media publication and audio/music rights, speaker/camera/mic controls, mute/ban/entry/follow/gifts, reconnect/error/empty states, accessibility, RTL/LTR and no unexpected charges. Do not publish this backend work without its own review.

Native Android public-facing UI is still a staged localization, not automatic translation of user-generated text. Older unused Firestore-era screens and administrative workflows remain secondary audit targets.

## Twelve-language native review

The multilingual branch adds French, Spanish, Italian, Portuguese, Russian, Persian, Urdu and Hindi to Arabic, English, Turkish and German. All 12 resource catalogs contain the same **888** UI keys and **26** corrected privacy keys, including the account settings/privacy contents and ad consent choices; format attributes and numeric placeholders are checked in isolated CI. Arabic, Persian and Urdu use RTL layout. The native locale picker persists the selected language and regional variants map to the supported base language. Unknown locales fall back to Arabic. The previously incorrect claim that services are reviewed before appearing has been replaced in the isolated multilingual review by the corrected native privacy panel and all 26 policy/control keys from privacy review commit `8ffd55bab35f03a2bd8b0ec55d23a0b8159c8511`. Advertising control stops only the current session; it does not claim persisted CMP consent or independent age verification. This is a factual source-backed engineering review, not a regulatory compliance certification. If the separate CMP review is integrated, update this callback/status to the real persisted consent and revocation controls and test again. This review does not translate user-provided messages/media or the server-side WebView source inventoried above; it must not be described as complete translation of every application surface.
