"""QA regression after the owner confirmed the read-only live API probe.

The observed result was a test order PAID EUR 100 minor, correct variant,
quantity one, risk NONE. These fixtures reproduce that result, not a second
live fetch. No production wallet, SMTP provider or real customer is accessed.
"""
import email
import email.policy
import unittest
import test_shopify_order_adapter as fixtures
from shopify_redeem_sandbox import Rejected

class ObservedDeliveryTest(unittest.TestCase):
    def setUp(self):
        self.harness = fixtures.AdapterTest('test_verified_cent_amount_email_single_redemption')
        self.harness.setUp()
        self.addCleanup(self.harness.doCleanups)

    def test_observed_none_risk_blocks_claim_and_inventory(self):
        h = self.harness
        # Reproduce the observed QA risk classification; do not promote it to ACCEPT.
        h.canonical = fixtures.fixture()
        h.canonical['risk']['recommendation'] = 'NONE'
        h.canonical['transactions'][0]['gateway'] = 'bogus'
        h.canonical.pop('email')  # Level 2 is intentionally absent.
        with self.assertRaisesRegex(Rejected, 'risk_unresolved'):
            h.send()
        self.assertEqual(h.lab.inventory()['available'], 1_000_000)
        self.assertEqual(h.lab.purchased_units('test-account-a'), 0)

    def test_fully_approved_synthetic_fixture_render_and_redeem_once(self):
        h = self.harness
        self.assertTrue(h.send())
        self.assertIsNone(h.send())
        self.assertIsNone(h.send(delivery='event-duplicate-new-id'))
        ref = h.adapter.reconcile(fixtures.GID, h.canonical).contact_ref
        self.assertIsNone(h.lab.simulate_delivery(123, 'test-contact-unauthorized'))
        delivered = h.lab.simulate_delivery(123, ref)
        mime = email.message_from_bytes(delivered['email']['mime_bytes'], policy=email.policy.default)
        self.assertTrue(mime['Subject'].startswith('[PREVIEW]'))
        self.assertIsNone(mime['To'])  # no recipient / network mail in this isolated test
        self.assertIn('CODE NOT VALID', mime.get_body(preferencelist=('plain',)).get_content())
        self.assertIn(delivered['code'], mime.get_body(preferencelist=('plain',)).get_content())
        self.assertIn('€1.00', mime.get_body(preferencelist=('plain',)).get_content())
        self.assertTrue(h.lab.redeem('test-account-a', delivered['code']))
        self.assertFalse(h.lab.redeem('test-account-a', delivered['code']))
        self.assertFalse(h.lab.redeem('test-account-b', delivered['code']))
        self.assertEqual(h.lab.purchased_units('test-account-a'), 107)
        self.assertEqual(h.lab.purchased_units('test-account-b'), 0)
        self.assertEqual(h.lab.inventory()['redeemed'], 107)
        self.assertEqual(h.lab.inventory()['available'], 999893)
        self.assertIsNone(h.lab.simulate_delivery(123, ref))

if __name__ == '__main__':
    unittest.main()
