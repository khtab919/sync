from datetime import datetime
from decimal import Decimal, InvalidOperation
from urllib.error import URLError
from urllib.request import urlopen
from xml.etree import ElementTree
from zoneinfo import ZoneInfo

from django.core.cache import cache
from .views import ApiError

IBAN = "TR850082900009491652391003"
BENEFICIARY = "Luay Elomar"

def transfer_rate():
    today = datetime.now(ZoneInfo("Europe/Istanbul")).date()
    key = "banktr:tcmb:selling:" + today.isoformat()
    saved = cache.get(key)
    if saved:
        return Decimal(saved)
    try:
        with urlopen("https://www.tcmb.gov.tr/kurlar/today.xml", timeout=5) as response:
            bulletin = ElementTree.fromstring(response.read(262144))
        date = datetime.strptime(bulletin.attrib["Tarih"], "%d.%m.%Y").date()
        if not 0 <= (today-date).days <= 7:
            raise ValueError("outdated bulletin")
        rate = Decimal(bulletin.findtext("./Currency[@CurrencyCode='USD']/ForexSelling") or "")
        if not rate.is_finite() or rate <= 0:
            raise ValueError("invalid quote")
    except (URLError, OSError, ValueError, InvalidOperation, KeyError, ElementTree.ParseError) as exc:
        raise ApiError("bank_exchange_rate_unavailable", 503) from exc
    cache.set(key, str(rate), 900)
    return rate

# Native legacy bank-transfer configuration. The original pair remains available
# for historical quote rendering; neither this helper nor the portal activates
# a new transfer destination until both private runtime values are valid.
BANK_IBAN_ENV = "RELAXIA_BANK_TRANSFER_IBAN"
BANK_RECIPIENT_ENV = "RELAXIA_BANK_TRANSFER_RECIPIENT"


def normalized_iban(value):
    import re
    candidate = "".join(str(value or "").split()).upper()
    if not re.fullmatch(r"TR[0-9]{24}", candidate):
        return ""
    remainder = 0
    for char in candidate[4:] + candidate[:4]:
        for digit in str(ord(char) - 55) if "A" <= char <= "Z" else char:
            remainder = (remainder * 10 + int(digit)) % 97
    return candidate if remainder == 1 else ""


def normalized_recipient(value):
    import unicodedata
    raw = str(value or "")
    if any(unicodedata.category(c).startswith("C") for c in raw):
        return ""
    candidate = unicodedata.normalize("NFC", raw.strip())
    return candidate if 2 <= len(candidate) <= 120 else ""


def configured_destination():
    import os
    raw_iban = os.environ.get(BANK_IBAN_ENV)
    raw_recipient = os.environ.get(BANK_RECIPIENT_ENV)
    legacy = normalized_iban(IBAN), normalized_recipient(BENEFICIARY)
    if raw_iban is None and raw_recipient is None:
        # Preserve existing installations until the explicitly paired update.
        return legacy if all(legacy) else None
    candidate = normalized_iban(raw_iban), normalized_recipient(raw_recipient)
    if not all(candidate):
        return None
    # Never relabel the historic IBAN with a different beneficiary.
    if candidate[0] == legacy[0] and candidate[1] != legacy[1]:
        return None
    return candidate


def quote_beneficiary(destination):
    # Old quotes persist the actual destination. This one-time rotation has a
    # fixed legacy pair and a current configured pair, with no schema change.
    # A subsequent rotation must preserve another historical mapping (or add a
    # recipient snapshot field); unknown historical destinations fail closed.
    canonical = normalized_iban(destination)
    legacy = normalized_iban(IBAN), normalized_recipient(BENEFICIARY)
    if canonical and canonical == legacy[0] and legacy[1]:
        return legacy[1]
    current = configured_destination()
    if canonical and current and canonical == current[0]:
        return current[1]
    raise ApiError("bank_quote_destination_unknown", 409)

