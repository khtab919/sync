"""OFFLINE REVIEW ONLY: EUR packages compared with existing app USD scale.

ECB reference is indicative only, not a transaction/settlement quote. An approved
merchant rate, versioned catalog and exact tax/discount handling are necessary
before showing an actual entitlement or accepting orders. No network calls.
"""
from dataclasses import dataclass
from decimal import Decimal, ROUND_HALF_UP
from datetime import date

EUR_TIERS = (1, 5, 10, 20, 35, 50, 75, 120)
USD_COINS = 100

@dataclass(frozen=True)
class IndicativeRate:
    usd_per_eur: Decimal
    observed_on: date
    source: str
    def __post_init__(self):
        if not isinstance(self.usd_per_eur, Decimal) or not self.usd_per_eur.is_finite() or not (Decimal(0)<self.usd_per_eur<Decimal(100)):
            raise ValueError("invalid indicative rate")
        if not isinstance(self.observed_on,date) or not self.source.strip():
            raise ValueError("rate provenance required")
    def units(self, eur: int) -> int:
        if type(eur) is not int or eur not in EUR_TIERS:
            raise ValueError("unsupported price tier")
        return int((Decimal(eur)*self.usd_per_eur*USD_COINS).quantize(Decimal("1"),rounding=ROUND_HALF_UP))

REFERENCE = IndicativeRate(Decimal("1.0662"),date(2026,12,29),
    "ECB reference rates, 2026-12-29; indicative, not for transactions")

if __name__ == "__main__":
    for tier in EUR_TIERS:
        print(f"EUR {tier}: {REFERENCE.units(tier)} indicative coins")
