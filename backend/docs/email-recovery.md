# Relaxia email recovery (web) — review only
Target: production source snapshot 5171a93. The existing Android password-reset contract is preserved, with an added HTML alternative. The new browser flow is separate and optional; it does not change registration or password login.

## Setup after the mailbox and DNS are verified
Configure SMTP in the Railway backend service from the provider's current instructions, using secret variables only:
- EMAIL_HOST, EMAIL_PORT, EMAIL_USE_TLS, EMAIL_HOST_USER, EMAIL_HOST_PASSWORD
- DEFAULT_FROM_EMAIL (e.g. Relaxia <support@relaxia.space>), never guess an actual credential.
Confirm authenticated SMTP works and SPF/DKIM/DMARC/MX are correctly published. Do not add credentials to Firebase JavaScript or this repository; the delivery account may require separate SMTP/app authorization.
SMTP is not tested against the real provider and no message has been sent externally.

Deploy only after validated, restorable production backups, staging tests, and owner authorization. Run migration 0051. Do not change existing Android endpoints. Add a link on the existing website pointing to the newly-deployed backend page, or map a dedicated HTTPS auth subdomain to it after verification. For example (only after verified deployment):
```html
<a href="https://relaxia-mobile-production.up.railway.app/account/recover/">استعادة حساب Relaxia</a>
```
Do not add this link until the route has been deployed and checked. The source Firebase site is a static APK landing page, not a live authentication client.

## Security
Six-digit codes are generated cryptographically, stored as keyed digests rather than plaintext, expire after 10 minutes, and are single-use. Five wrong attempts consume the challenge. At most three sends/email/hour, with 60-second resend cooldown and preexisting per-IP endpoint rate limit. Active, unique-email, non-staff account only. Password or email changes invalidate a challenge. Password reset revokes API sessions and push tokens. Requests return the same generic response for eligible and absent mailboxes; synchronous SMTP latency can leak timing, so use a reviewed queue with consistent enqueue behavior if adding a future public sign-in path. Delivery failure invalidates the code and logs no code or mailbox address.
Old mobile recovery remains separate and existing Android clients continue to receive their original token format. Legacy Django token becomes invalid on password change. Existing registration does not prove ownership of the submitted address and profiles' identity verification is not email verification, so do not enable email-only/passwordless sign-in or change email verification policy without a proper verified-email enrollment flow, account recovery/migration policy, and human review. No expanded admin entry point.

## Validation
Run with Django 5.2 and in-memory SQLite:
```sh
DJANGO_SECRET_KEY=testing-only LAYALI_TESTING=1 POSTGRES_PASSWORD=test ALLOWED_HOSTS=testserver,localhost python manage.py test core.test_email_recovery core.test_comprehensive
```
Tests exercise the HTTP entrypoint, actual Django locmem multipart email, expiry, reuse, rate/cooldown, staff exclusion, transport failure, missing configuration, and legacy mobile flow. Postgres concurrency, physical Android appearance, browser screenshot and real mailbox delivery remain to be verified before deploying.
