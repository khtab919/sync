# Relaxia — source-only payment, administration and advertising audit

Exact inspected bases: backend ebb4a8be90c543c135b564db23bc852657229ef7;
Android 33843752e60a585cc12d5c28fc1b7904850d8792. No customer records, actual
receipts, live provider calls, transactions, advertisements, database migrations,
APK signing, deployment or policy activation. All references below refer to the
unmodified exact audit bases unless marked review.

## Confirmed findings and narrow review fixes

| Priority | Evidence | Review-only correction |
|---|---|---|
| High | backend/core/admin_security.py:56 allows seller POST with users.edit; backend/core/commerce.py:415–429 unconditionally returns all top-up amounts, transaction references, names, receipts, gateway IDs. | Scope each returned category before query/grant construction: finance.view for financial rows, users.view for seller rows. No new permissions. Actual media serving independently checks finance.view at commerce.py:31–38; signed URL alone was not sufficient to read the receipt. The metadata leak was nevertheless real. |
| High | backend/core/admin_security.py:105–110 checks withdrawal freeze only for obsolete action=paid; actual URL backend/config/urls.py routes to wallet_v2.payouts at wallet_v2.py:158–267, whose approve/dispatch/verify paths did not use those guards. | Block new approve/dispatch/verify on disabled withdrawals or restricted recipient, before contacting providers. Reject/release and signed callback reconciliation remain possible. An already started outbound operation still needs reconciliation; never retry a timed-out payout as a new payout. |
| High | backend/core/admin_security.py:81 payments switch missed /api/stripe/checkout and /api/nowpayments/direct despite existing quotes. stripe_checkout.py:128 and nowpayments.py:88 can initiate new provider orders. | Gate those new creation endpoints before provider code, while signed settlement/status verification on an already initiated order is not blocked. |
| High | backend/core/admin_security.py:57 default finance.approve write scope allowed payment-settings mutation; commerce.py:324–355 changes merchant destination/rates. | Require settings.edit in addition to finance approval for write. Owner remains authorized; read behavior unchanged. A finance reviewer alone must not redirect deposit funds. |
| High, scoped admin | backend/core/platform_features.py:39–60 permitted a finance-scoped admin who is a booking participant to call refund on the ordinary /api/bookings/<id> route. The independent approval wrapper runs only for /api/admin/ at views.py:83–87. | Administrative refund must use the actual administrative endpoint; original customer cancel/seller reject remain unchanged. |
| Medium–high, provider race | backend/core/nowpayments.py:158–176 could adopt the first payment ID from a signed callback before merchant creation had independently bound a provider ID; direct-network validation only ran when payment_id already existed. This is not an unauthenticated-credit exploit. | Fail closed when both invoice_id and payment_id are still unbound; reconcile uncertain creation before credit. Existing valid signed retries remain idempotent. |
| Medium | backend/core/commerce.py:289–290 and Android CoinShopScreen.kt:292/376/404 could display an old credit as successful when review_required was set by refund/dispute. | Prioritize review status over credited; display Arabic review notice, no suggestion to pay again. No balance debit or refund rule changed. |
| Medium, dormant | backend config contains no /api/ads/placements or ad_rewards.py on exact backend. Android ServerAppScreen.kt:695–719 read first-party cards without explicit approval state and ReelSponsors.kt:18–21 allowed broad HTTPS URLs. | Separate native review requires strict enabled+approved and provider=first_party, campaign approved, same-origin HTTPS creative/landing, ≥6 organic items, no stale/no-fill ads, only genuine eligible foreground organic reel feed. No ExoClick/AdMob SDK or third-party serving enabled. |

## Remaining gates / risks (not patched)

* High governance: current wallet_v2.payouts uses finance.approve for one
  administrator's approve/dispatch/verify; admin_security.financial_target
  protects legacy paid action, not the live payout workflow. A two-person
  independent approval for actual dispatch, per-role amount limits and
  reconciliation queue should be designed explicitly; do not silently change
  the owner's removed-TOTP preference. Provider verification codes are not
  approval tokens and must not be exposed in logs.
* High conditional Stripe ordering: stripe_checkout.py:267–280 ignores an
  out-of-order refund/dispute event whose payment intent is not yet linked.
  Stripe creation/session verification is otherwise request-bound and signed.
  Durable event IDs/order-independent reconciliation and provider recheck are
  a separate design/schema decision; this source-only patch creates no schema.
  Already credited disputed funds are flagged for review, not automatically
  removed from a customer's balance.
* Medium provider transport: Stripe stripe_checkout.py:77 and payout
  wallet_v2.py:114 use urlopen's redirect behavior, while nowpayments.py:24–26
  explicitly disallows redirects. Restrict redirects, size bounds, timeout
  ownership and immutable provider references in a future provider-reviewed
  change; never send test calls to real merchant accounts.
* Medium address safety: wallet_v2.py:26–33 validates network syntax only;
  Tron Base58Check and EVM address/checksum validation should be added with
  migration-free fixture review before any actual payout. Old legacy
  withdrawal requests are retained and cannot dispatch without a valid
  supported network; no legacy row removed.
* Medium manual credits: mobile_admin.py:82–102 locks admin/customer and
  wallet, validates unique UUID, amount and replay conflict, records audit;
  manual credit is deliberately single-admin per admin_security.py:117–125.
  This is a governance risk for elevated finance roles; add a dual approval
  policy and amount limits only after explicit owner decision.
* Source proves Wallet.save models.py:70–76 saves/clamps earned_coins whenever
  balance changes (so finance.py:29–31 and wallet_v2.py:317–320 do persist
  earned changes despite their narrow update_fields). Withdrawable is bounded
  by actual earned coins less pending withdrawals and available balance,
  models.py:78–82. Purchased and promotional balances are not automatically
  eligible for cash withdrawal. No finding of a live loss is asserted.
* Existing manual USDT method displays BEP20 and configured merchant
  destination, not the previously discussed Tron rail; native electronic
  gateways are disabled with "قريباً" (CoinShopScreen.kt:458–473). Never change
  the destination/network without separately verifying the merchant address,
  provider approval and user's current selection.
* Source contains a paid randomized wheel. No odds, spending, rewards or
  enablement changed; keep disabled pending independent platform, eligibility
  and applicable legal review. Do not use advertisements to encourage paid
  spins or treat promotional points as money.
* ExoClick product compliance message is not placement/site/zone approval;
  publisher direct-APK registration and Customer Success are still pending.
  Google AdMob identity verification is also not ad-serving approval. No
  actual traffic, impression, rewarded credit, campaign or provider activity
  has been verified. Do not publish tags, bypass store listing or activate
  ads until verified placement approvals and privacy/consent conditions.

## Before/after design guidance (recommendations only)

- **Coin store:** keep the exact selected coin pack, quoted amount/currency and
  expiration together. Explicitly distinguish available, reserved, earned
  withdrawable and promotional balances; never label promo points as cash.
  Existing manual receipt remains pending until reviewed. Show the payment
  network and verified destination before copy, mark unavailable gateways
  "قريباً" without actionable purchase buttons, and display reconciliation
  status before any success label. Never tell a customer to repeat a payment
  if provider status is uncertain.
- **Admin:** clearly group user moderation, finance review, payout execution
  and merchant settings. Role-specific panels must omit unauthorized data,
  not just hide buttons client-side. Show reason, exact amount/network,
  status and immutable reference before irreversible actions; distinguish
  pending, held, dispatched, provider verification, settled, rejected and
  review-needed. Avoid exposing payment credentials, full receipts or
  financial records in user-only roles.
- **Ads:** if an authorized network later passes review, label distinctly
  "إعلان" or "إعلان ممول", offer obvious skip/close, at most one after six
  organic reels, no autoplay surprise/click coercion or paid reward without
  separately approved policy. No ads in private chat, calls, rooms, payments,
  withdrawal, admin, purchase dialogs or sensitive content. No-fill, error
  and revoked approval must remove the card and preserve organic navigation.
  Existing dormant first-party sponsor card is not evidence of network SDK
  integration, impression logging, consent or revenue.

## Verification and release gate

Use only isolated synthetic users, synthetic receipts, test secrets, mocked
provider methods and a fresh test database. Run payment boundary, wallet,
manual funding, provider callback, admin and complete backend tests; run
PostgreSQL checks for locks/concurrency and unchanged migration plan.
Native review must compile, run existing 11.7.38 tests and dedicated parser/
payment-state synthetic tests. No real Android network ad traffic or real
payment is part of verification. No app version change in these reviews.
Do not deploy until root/user explicitly approves, latest backend/native
changes are merged and full exact CI passes. No schema migration included.
