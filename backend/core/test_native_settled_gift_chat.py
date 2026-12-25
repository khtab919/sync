from datetime import datetime, timezone
from types import SimpleNamespace
from unittest.mock import patch
from django.test import SimpleTestCase
from .live_stage import confirmed_gift_chat_rows


class SettledGiftChatProjectionTest(SimpleTestCase):
    def test_only_settled_operations_and_stable_public_fields(self):
        row = object()
        event = SimpleNamespace(
            pk=32, gift_code="gift_heart", gift_name="قلب", symbol="♥",
            combo_count=2, operation=SimpleNamespace(buyer_id=5, creator_id=9),
            created_at=datetime(2026, 12, 25, tzinfo=timezone.utc),
        )
        with patch("core.live_stage.LiveGiftEvent.objects.filter") as query:
            query.return_value.select_related.return_value.order_by.return_value.__getitem__.return_value = [event]
            result = confirmed_gift_chat_rows(row)
            query.assert_called_once_with(broadcast=row, operation__status="settled")
        self.assertEqual(result,[{
            "id":32,"code":"gift_heart","sender_id":5,"recipient_id":9,
            "name":"قلب","symbol":"♥","combo_count":2,"settled":True,
            "created_at_ms":int(event.created_at.timestamp()*1000)
        }])
        self.assertNotIn("total_price_cents",result[0])
