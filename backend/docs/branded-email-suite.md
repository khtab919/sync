# Relaxia branded bilingual emails — review only
Extends OTP review commit 1558190. 13 reusable Arabic + English Royal Blue HTML/plaintext message types. No email recipient or code is embedded in source. Synthetic gallery available separately.

## Enablement and actual behavior
**Disabled by default**: RELAXIA_TRANSACTIONAL_EMAIL_ENABLED=0. Keep disabled in production until mailbox DNS (SPF, DKIM, DMARC), actual SMTP, privacy disclosure, staging, and owner review are complete. Configure EMAIL_HOST/PORT/TLS/HOST_USER/HOST_PASSWORD/DEFAULT_FROM_EMAIL via secrets only. Configure RELAXIA_EMAIL_PUBLIC_ORIGIN to the exact HTTPS backend origin (not a path or user-supplied value). No live external send was attempted.

New voluntary email ownership proof:
- Authenticated POST /api/account/email-verification/request with current_password. It sends a signed link, expires in 15 minutes, at most three requests per hour and one per minute.
- GET /account/verify-email/ takes token from fragment (not URL query/access log); explicit button POSTs /api/account/email-verification/confirm. Single use, bound to existing user and current normalized email. No password change, no auth token or identity/profile permission change. Staff not eligible. Email changes revoke mailbox proof. Original app login/register/recovery contracts remain unchanged. No new passwordless login.
- Current app does not have a button for the new authenticated proof request; add it in a separate client review before user rollout. Existing unverified accounts receive no new transactional outbox messages. Old reset functionality stays compatible.

## Automatic event hooks (only switch on after verification)
- Welcome: after successful mailbox confirmation, once/address proof.
- Login alert: after successful password authentication; each distinct issued session.
- Recovery: existing opt-in OTP flow uses shared branding; legacy recovery remains compatible.
- Password changed: legacy reset, numeric reset and authenticated password update.
- Top-up receipt: existing confirmed Stripe/NowPayments credit or verified manual credit.
- Purchase receipt: only existing settled paid reel/photo unlock routes. Generic opaque ledger reference, no title, private photos, amounts, sensitive external transfer identifiers, or tax claims.
- Booking: accepted and cancellation/refund transitions for the buyer only, not provider.
- Withdrawal: pending, administrator approved, rejected, and signed provider FINISHED. No arbitrary claim that payout succeeded; email points to actual in-app record.
- VIP: actual authorized BenefitGrant creation for kind vip. Grant reference only.
Outbox uses a unique event digest and verified mailbox digest, commits with business event (never calls SMTP there). Do not backfill old events. On worker execution, rechecks address/proof, claims once before SMTP, stable Message-ID, records sent/skipped/uncertain. SMTP cannot guarantee exactly-once physical delivery; an uncertain result or worker crash leaves an explicit non-retried state (sending/uncertain). A reviewed operator must reconcile before resending; never blindly retry. Worker command `python manage.py deliver_relaxia_mail --limit 25`; no scheduler installed. Database migrations are additive.

## Template-only / pending
- Promotional offer template requires an HTTPS unsubscribe link. NO marketing sender or campaign endpoint is exposed. Explicit separate marketing opt-in/consent history, functional unsubscribe, legal policy and rate limit must be implemented and tested before any marketing. Do not use transaction consent for marketing.
- Security alert email-address changed remains template only until a policy and verified prior-address notification flow are designed; don't leak activity to an unverified or stale inbox.
- Additional purchases/other withdrawal transitions not hooked are represented only in templates, not implied to send.
- No account identity verification stamp is changed by email verification. No external OTP, bank/payment or other provider connector is changed.
- Existing plain legacy recovery token contract remains; new 6-digit recovery uses shared style. Real SMTP, PostgreSQL concurrency, inbox rendering across clients, client request UI and actual DNS need staging review.

## Test
Use LAYALI_TESTING=1 and test-only secret/credentials. New unit tests use Django locmem transport, inspect Arabic/English and safe HTML, token expiry/replay/address binding, disabled unverified recipient, outbox idempotence, transaction rollback, worker uncertainty, login hook. Never send real email during tests.
