"""Offline renderer for the prepared Relaxia transactional redemption mail.

No receiver address, SMTP transport, API client, production settings, or send
method. The MIME bytes are a test artifact built inside the fake worker after
its canonical paid-order and claim checks. Always mark them as a preview.
"""
from __future__ import annotations

from email.message import EmailMessage
from email.policy import SMTP
from hashlib import sha256
from html import escape
from pathlib import Path
import re

ASSETS = Path(__file__).with_name("redemption_email")
SUPPORTED_LOCALES = frozenset({"de", "en"})
TEST_SUPPORT = re.compile(r"test-[a-z0-9][a-z0-9-]{0,47}@relaxia-sandbox\.invalid\Z")
TEST_REF = re.compile(r"test-[A-Za-z0-9_-]+\Z")
CODE = re.compile(r"RC-[A-Za-z0-9_-]{32}\Z")
FIELDS = frozenset({"order_reference", "amount_display", "credit_quantity", "redemption_code", "support_email"})
PLACEHOLDER = re.compile(r"\{\{\s*([a-z_]+)\s*\}\}")
PREVIEW_BLOCK = re.compile(r"\{% if preview %\}(.*?)\{% endif %\}", re.DOTALL)


class EmailTemplateRejected(ValueError):
    """Malformed or incomplete synthetic mail; no message was submitted."""


def _render(template: str, values: dict[str, str], *, html: bool) -> str:
    if set(values) != FIELDS:
        raise EmailTemplateRejected("email_fields_mismatch")
    if set(PLACEHOLDER.findall(template)) != FIELDS:
        raise EmailTemplateRejected("email_template_fields_mismatch")
    if html:
        template, count = PREVIEW_BLOCK.subn(r"\1", template)
        if count != 1:
            raise EmailTemplateRejected("email_preview_label_required")
    result = PLACEHOLDER.sub(
        lambda match: escape(values[match.group(1)], quote=True) if html else values[match.group(1)],
        template,
    )
    if "{{" in result or "{%" in result:
        raise EmailTemplateRejected("unresolved_email_template_fields")
    return result


def render_sandbox_email(*, locale: str, receipt_reference: str, gross_minor: int,
                         currency: str, units: int, code: str, support_email: str | None,
                         delivery_key: str) -> dict[str, str | bytes]:
    """Render an inline-image, text+HTML MIME preview, never send it.

    All fields come from the checked encrypted outbox or the explicit fixture
    configuration. No support address or allotment is inferred or fabricated.
    """
    if type(locale) is not str or locale not in SUPPORTED_LOCALES:
        raise EmailTemplateRejected("unsupported_email_locale")
    if type(support_email) is not str or not TEST_SUPPORT.fullmatch(support_email):
        raise EmailTemplateRejected("verified_synthetic_support_required")
    if (type(receipt_reference) is not str or not TEST_REF.fullmatch(receipt_reference)
        or type(delivery_key) is not str or not TEST_REF.fullmatch(delivery_key)
        or type(gross_minor) is not int or gross_minor <= 0 or currency != "EUR"
        or type(units) is not int or units <= 0 or type(code) is not str or not CODE.fullmatch(code)):
        raise EmailTemplateRejected("invalid_email_order_fields")
    euros, cents = divmod(gross_minor, 100)
    amount = f"{euros},{cents:02d} €" if locale == "de" else f"€{euros}.{cents:02d}"
    values = {"order_reference": receipt_reference, "amount_display": amount,
        "credit_quantity": str(units), "redemption_code": code, "support_email": support_email}
    html = _render((ASSETS / f"redemption-{locale}.html").read_text(encoding="utf-8"), values, html=True)
    text = _render((ASSETS / f"redemption-{locale}.txt").read_text(encoding="utf-8"), values, html=False)
    preview_label = "DESIGNVORSCHAU · KEIN GÜLTIGER CODE" if locale == "de" else "DESIGN PREVIEW · CODE NOT VALID"
    if preview_label not in html or html.count("cid:relaxia-hero") != 1:
        raise EmailTemplateRejected("email_design_asset_mismatch")
    text = preview_label + "\n\n" + text
    subjects = dict(line.split(": ", 1) for line in
                    (ASSETS / "subjects.txt").read_text(encoding="utf-8").splitlines())
    if set(subjects) != SUPPORTED_LOCALES or any(not value.strip() for value in subjects.values()):
        raise EmailTemplateRejected("email_subjects_mismatch")
    subject = ("[VORSCHAU] " if locale == "de" else "[PREVIEW] ") + subjects[locale]
    hero = (ASSETS / "relaxia-hero.jpg").read_bytes()
    if not hero.startswith(b"\xff\xd8\xff") or len(hero) > 100_000:
        raise EmailTemplateRejected("email_image_invalid")

    mail = EmailMessage(policy=SMTP)
    mail["Subject"] = subject
    mail.set_content(text, cte="quoted-printable")
    mail.add_alternative(html, subtype="html", cte="quoted-printable")
    related = mail.get_payload()[1]
    related.add_related(hero, maintype="image", subtype="jpeg",
        cid="<relaxia-hero>", filename="relaxia-hero.jpg", disposition="inline")
    # Stable, nonsecret MIME boundaries, so an allowed resend remains the same
    # message. No code in any header, filename, idempotency key, or URL.
    boundary = sha256(delivery_key.encode("ascii")).hexdigest()[:32]
    mail.set_boundary("relaxia-alt-" + boundary)
    related.set_boundary("relaxia-img-" + boundary)
    return {"subject": subject, "text": text, "html": html, "mime_bytes": mail.as_bytes()}
