import json
import os
from unittest.mock import patch

from django.contrib.auth import get_user_model
from django.test import Client, TestCase, override_settings

from .models import Wallet
from .sponsored_reels import sponsor_cards
from .views import issue_token


PATH = '/api/ads/placements'
KEYS = ('RELAXIA_SPONSORED_REELS_ENABLED', 'RELAXIA_SPONSORED_REELS_JSON', 'RELAXIA_SPONSOR_HTTPS_HOSTS')
SAMPLE = {
    'id': 'sponsor1', 'title': 'مساحة إعلانية', 'description': 'تعرف على الراعي',
    'image_url': 'https://sponsor.example/creative.webp',
    'landing_url': 'https://sponsor.example/details',
}


@override_settings(SECURE_SSL_REDIRECT=True)
class SponsoredReelsTests(TestCase):
    def setUp(self):
        self.client = Client(HTTP_X_FORWARDED_PROTO='https')
        self.user = get_user_model().objects.create_user(username='ad-qa')
        self.headers = {'HTTP_AUTHORIZATION': f'Bearer {issue_token(self.user)}'}

    def test_guest_has_no_placements(self):
        self.assertEqual(self.client.get(PATH).status_code, 401)

    def test_default_off_and_post_cannot_award_coins(self):
        with patch.dict(os.environ, dict(zip(KEYS, ('0', json.dumps([SAMPLE]), 'sponsor.example')))):
            resp = self.client.get(PATH, **self.headers)
            self.assertEqual(resp.status_code, 200)
            self.assertEqual(resp.json(), {'reels': {'every': 6, 'cards': []}, 'rewarded': {'enabled': False}, 'admob_native': {'enabled': False}})
        wallet, _ = Wallet.objects.get_or_create(user=self.user)
        self.assertEqual(self.client.post(PATH, {'coins': 50}, **self.headers).status_code, 405)
        wallet.refresh_from_db()
        self.assertEqual((wallet.balance_cents, wallet.earned_coins), (0, 0))

    def test_enabled_returns_only_valid_unique_cards_and_is_not_cached(self):
        spoof = dict(SAMPLE, id='bad', landing_url='https://sponsor.example@elsewhere.example/')
        with patch.dict(os.environ, dict(zip(KEYS, ('1', json.dumps([spoof, SAMPLE, SAMPLE]), 'sponsor.example')))):
            resp = self.client.get(PATH, **self.headers)
            self.assertEqual(resp.json()['reels']['cards'], [SAMPLE])
            self.assertEqual(resp.headers['Cache-Control'], 'private, no-store')

    def test_fail_closed_and_skip_unapproved_assets(self):
        for url in ('http://sponsor.example', 'https://sponsor.example:123/x',
                    'https://sponsor.example/o p', 'https://127.0.0.1', 'https://sponsor.internal',
                    'javascript:alert(1)', 'https://sponsor.example\\@bad.example'):
            self.assertEqual(sponsor_cards(json.dumps([dict(SAMPLE, landing_url=url)]),
                                           'sponsor.example,127.0.0.1,sponsor.internal'), [], url)
        self.assertEqual(sponsor_cards('{' * 32001, 'sponsor.example'), [])
        self.assertEqual(sponsor_cards('not-json', 'sponsor.example'), [])
        self.assertEqual(sponsor_cards(json.dumps([dict(SAMPLE, image_url='https://bad.example/x')]),
                                       'sponsor.example')[0]['image_url'], '')
