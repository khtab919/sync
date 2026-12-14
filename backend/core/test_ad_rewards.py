import base64
import json
import os
from datetime import timedelta
from unittest.mock import patch
from urllib.parse import urlencode

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from django.contrib.auth import get_user_model
from django.test import Client, TestCase, override_settings
from django.utils import timezone

from .models import AdRewardAttempt, Wallet
from .views import issue_token


ROOT = '/api/ads/rewarded/'
UNIT = 'ca-app-pub-3940256099942544/5224354917'


@override_settings(SECURE_SSL_REDIRECT=True)
class AdRewardTests(TestCase):
    def setUp(self):
        self.client = Client(HTTP_X_FORWARDED_PROTO='https')
        self.user = get_user_model().objects.create_user(username='promo-test')
        self.other = get_user_model().objects.create_user(username='promo-other')
        self.auth = {'HTTP_AUTHORIZATION': 'Bearer ' + issue_token(self.user)}
        self.other_auth = {'HTTP_AUTHORIZATION': 'Bearer ' + issue_token(self.other)}
        self.signer = ec.generate_private_key(ec.SECP256R1())
        public = self.signer.public_key().public_bytes(serialization.Encoding.DER,
                                                       serialization.PublicFormat.SubjectPublicKeyInfo)
        self.addCleanup(patch.stopall)
        patch.dict(os.environ, {'RELAXIA_ADMOB_REWARDED_ENABLED': '1', 'RELAXIA_ADMOB_REWARDED_UNIT': UNIT,
                                'RELAXIA_ADMOB_REWARD_AMOUNT': '5', 'RELAXIA_ADMOB_PUBLIC_KEYS_JSON': json.dumps(
            {'keys': [{'keyId': 42, 'base64': base64.b64encode(public).decode()}]})}).start()

    def start(self, auth=None):
        response = self.client.post(ROOT + 'attempt', '{}', content_type='application/json', **(auth or self.auth))
        self.assertEqual(response.status_code, 200)
        return response.json()['attempt']

    def callback(self, target, **overrides):
        fields = dict(ad_unit=UNIT.split('/')[1], custom_data=target, reward_amount='5', reward_item='promo_coins',
                      timestamp=str(int(timezone.now().timestamp() * 1000)), transaction_id='aabbcc0011223344')
        fields.update(overrides)
        payload = urlencode(sorted(fields.items()))
        token = base64.urlsafe_b64encode(self.signer.sign(payload.encode(), ec.ECDSA(hashes.SHA256()))).decode().rstrip('=')
        return ROOT + 'admob?' + payload + '&signature=' + token + '&key_id=42'

    def test_awards_once_and_cannot_be_spent_from_wallet(self):
        target = self.start()
        self.assertEqual(self.start(), target)
        confirm = self.callback(target)
        self.assertEqual(self.client.get(confirm).status_code, 200)
        self.assertEqual(self.client.get(confirm).status_code, 200)
        self.assertEqual(self.client.get(ROOT + 'status', **self.auth).json(), {'promo_coins': 5})
        self.assertEqual(self.client.get(ROOT + 'status', **self.other_auth).json(), {'promo_coins': 0})
        wallet, _ = Wallet.objects.get_or_create(user=self.user)
        self.assertEqual((wallet.balance_cents, wallet.earned_coins, wallet.withdrawable()), (0, 0, 0))

    def test_tamper_abandon_untrusted_ad_and_cross_account_replay(self):
        target = self.start()
        callback = self.callback(target)
        self.assertEqual(self.client.get(callback.replace('reward_amount=5', 'reward_amount=50')).status_code, 403)
        self.assertEqual(self.client.get(self.callback(target, ad_unit='5555555555')).status_code, 400)
        self.assertEqual(self.client.get(ROOT + 'status', **self.auth).json(), {'promo_coins': 0})
        self.assertEqual(self.client.get(callback).status_code, 200)
        other_target = self.start(self.other_auth)
        self.assertEqual(self.client.get(self.callback(other_target)).status_code, 409)

    def test_expired_and_protected(self):
        target = self.start()
        self.assertEqual(self.client.get(ROOT + 'status').status_code, 401)
        AdRewardAttempt.objects.filter(pk=target).update(expires_at=timezone.now() - timedelta(seconds=5))
        self.assertEqual(self.client.get(self.callback(target)).status_code, 400)
        with patch.dict(os.environ, {'RELAXIA_ADMOB_REWARDED_ENABLED': '0'}):
            self.assertEqual(self.client.get(self.callback(target)).status_code, 404)
            self.assertEqual(self.client.get('/api/ads/placements', **self.auth).json()['rewarded'], {'enabled': False})

    def test_attempts_are_daily_limited(self):
        for _ in range(5):
            target = self.start()
            AdRewardAttempt.objects.filter(pk=target).update(expires_at=timezone.now() - timedelta(seconds=1))
        denied = self.client.post(ROOT + 'attempt', '{}', content_type='application/json', **self.auth)
        self.assertEqual(denied.status_code, 429)
