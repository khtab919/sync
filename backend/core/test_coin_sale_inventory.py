from django.db import IntegrityError, transaction
from django.test import TestCase
from core.models import CoinSaleInventory, Wallet

class CoinSaleInventoryTests(TestCase):
    def test_migration_seeds_exactly_one_million_without_crediting_wallets(self):
        inventory = CoinSaleInventory.objects.get()
        self.assertEqual((inventory.total_units,inventory.available_units,inventory.issued_units,inventory.reserved_units),(1_000_000,1_000_000,0,0))
        self.assertEqual(Wallet.objects.count(),0)
    def test_overallotment_fails(self):
        with self.assertRaises(IntegrityError), transaction.atomic():
            CoinSaleInventory.objects.filter(pk="relaxia-retail").update(issued_units=1_000_001)
        self.assertEqual(CoinSaleInventory.objects.get().available_units,1_000_000)
    def test_duplicate_stock_fails(self):
        for key in ("relaxia-retail","other"):
            with self.assertRaises(IntegrityError), transaction.atomic():
                CoinSaleInventory.objects.create(key=key)
        self.assertEqual(CoinSaleInventory.objects.count(),1)
