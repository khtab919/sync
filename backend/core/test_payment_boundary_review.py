"""Synthetic endpoint security regressions; no external provider calls or real transactions."""
import hashlib
import hmac
import json
import uuid
from datetime import timedelta
from decimal import Decimal
from unittest.mock import patch

from django.contrib.auth import get_user_model
from django.test import TestCase, override_settings
from django.utils import timezone

from .models import (AccountSanction, AdminAccess, AdminFeature, Booking,
                     FinancialOperation, GatewayInvoice, PaymentSettings, Profile,
                     SellerApplication, Service, StripeCheckout, TopUp, TopUpQuote,
                     UploadedMedia, Wallet, Withdrawal)
from .views import issue_token


@override_settings(SECURE_SSL_REDIRECT=False,
                   PASSWORD_HASHERS=['django.contrib.auth.hashers.MD5PasswordHasher'])
class PaymentBoundaryReviewTests(TestCase):
    def setUp(self):
        User=get_user_model()
        self.owner=User.objects.create_superuser('boundary-owner','owner@example.invalid','test-only-pass')
        self.users=User.objects.create_user('boundary-users',password='test-only-pass',is_staff=True)
        self.finance=User.objects.create_user('boundary-finance',password='test-only-pass',is_staff=True)
        self.customer=User.objects.create_user('boundary-customer',password='test-only-pass')
        self.tokens={}
        for user in (self.owner,self.users,self.finance,self.customer):
            Profile.objects.create(user=user)
            Wallet.objects.create(user=user,balance_cents=5000 if user==self.customer else 0,
                                  earned_coins=5000 if user==self.customer else 0)
            self.tokens[user.pk]=issue_token(user)
        AdminAccess.objects.create(user=self.users,role='users')
        AdminAccess.objects.create(user=self.finance,role='finance')

    def post(self,path,data,user=None):
        actor=user or self.customer
        return self.client.post(path,json.dumps(data),content_type='application/json',
                                HTTP_AUTHORIZATION='Bearer '+self.tokens[actor.pk])

    def get(self,path,user):
        return self.client.get(path,HTTP_AUTHORIZATION='Bearer '+self.tokens[user.pk])

    def quote(self,method='nowpayments'):
        return TopUpQuote.objects.create(user=self.customer,method=method,amount_cents=1000,
            bonus_cents=0,payment_amount=Decimal('10'),payment_currency='USD',
            destination='synthetic only',expires_at=timezone.now()+timedelta(minutes=20))

    def test_seller_review_does_not_return_finance_records_or_receipt_grants(self):
        media=UploadedMedia.objects.create(owner=self.customer,purpose='receipt',mime='image/jpeg',size=12)
        topup=TopUp.objects.create(user=self.customer,amount_cents=1000,
            transaction_hash='synthetic-private-reference',receipt=media)
        GatewayInvoice.objects.create(quote=self.quote(),invoice_id='1001')
        StripeCheckout.objects.create(quote=self.quote('stripe'),session_id='cs_test_synthetic')
        seller=SellerApplication.objects.create(user=self.customer,description='Synthetic application')
        with patch('core.commerce.grant_url',side_effect=AssertionError('unauthorized receipt grants')) as grant:
            response=self.post('/api/admin/requests',{'kind':'seller','id':seller.pk,
                'decision':'approve','review_note':'Synthetic seller review'},self.users)
        self.assertEqual(response.status_code,200,response.content)
        self.assertEqual({row['kind'] for row in response.json()['items']},{'seller'})
        self.assertNotIn('synthetic-private-reference',response.content.decode())
        grant.assert_not_called()
        seller.refresh_from_db();topup.refresh_from_db()
        self.assertEqual(seller.status,'approved')
        self.assertEqual(topup.status,'pending')
        self.assertEqual(Wallet.objects.get(user=self.customer).balance_cents,5000)
        owner_rows=self.get('/api/admin/requests',self.owner)
        self.assertEqual(owner_rows.status_code,200)
        self.assertTrue({'seller','topup','gateway'} <= {row['kind'] for row in owner_rows.json()['items']})

    def test_finance_approver_without_settings_permission_cannot_redirect_deposits(self):
        row,_=PaymentSettings.objects.update_or_create(pk=1,defaults={'shamcash_enabled':False,'shamcash_account':'original-synthetic-destination'})
        payload={'enabled':True,'currency':'USD','account':'different-synthetic-destination',
                 'rate':'1','reason':'Synthetic settings change'}
        denied=self.post('/api/admin/payment-settings',payload,self.finance)
        self.assertEqual(denied.status_code,403,denied.content)
        row.refresh_from_db()
        self.assertFalse(row.shamcash_enabled)
        self.assertEqual(row.shamcash_account,'original-synthetic-destination')

    def test_payments_emergency_stops_existing_quote_gateway_creation_before_provider(self):
        now=self.quote();stripe=self.quote('stripe')
        AdminFeature.objects.create(key='payments',enabled=False,reason='Synthetic emergency test')
        with patch('core.nowpayments.provider_request',side_effect=AssertionError('no real provider')) as np, \
             patch('core.stripe_checkout._stripe_api_create',side_effect=AssertionError('no real provider')) as sp:
            for path,row in [('/api/nowpayments/invoices',now),('/api/nowpayments/direct',now),
                             ('/api/stripe/checkout',stripe)]:
                response=self.post(path,{'quote_id':str(row.pk)})
                self.assertEqual(response.status_code,503,response.content)
                self.assertEqual(response.json()['error'],'feature_maintenance')
            np.assert_not_called();sp.assert_not_called()
        self.assertFalse(GatewayInvoice.objects.exists())
        self.assertFalse(StripeCheckout.objects.exists())

    def withdrawal(self,status):
        Wallet.objects.filter(user=self.customer).update(reserved_cents=1000)
        return Withdrawal.objects.create(user=self.customer,amount_cents=1000,network='usdttrc20',
            destination='T'+'A'*33,request_key=uuid.uuid4(),status=status,
            provider_batch_id='999' if status=='verification_required' else None)

    def payout(self,row,action):
        return self.post('/api/admin/payouts',{'id':str(row.pk),'action':action,
            'reason':'Synthetic admin payout review','verification_code':'123456'},self.owner)

    def test_withdrawals_emergency_blocks_new_outbound_and_reject_can_release(self):
        row=self.withdrawal('approved')
        AdminFeature.objects.create(key='withdrawals',enabled=False,reason='Synthetic emergency')
        with patch('core.wallet_v2._payout_create',side_effect=AssertionError('no provider')) as create, \
             patch('core.wallet_v2._payout_verify',side_effect=AssertionError('no provider')) as verify:
            for state,action in [('pending','approve'),('approved','dispatch'),('verification_required','verify')]:
                Withdrawal.objects.filter(pk=row.pk).update(status=state,provider_batch_id='999' if action=='verify' else None)
                denied=self.payout(row,action)
                self.assertEqual(denied.status_code,503,denied.content)
                self.assertEqual(denied.json()['error'],'feature_maintenance')
                row.refresh_from_db()
                self.assertEqual(row.status,state)
            create.assert_not_called();verify.assert_not_called()
        self.assertEqual(Wallet.objects.get(user=self.customer).reserved_cents,1000)
        Withdrawal.objects.filter(pk=row.pk).update(status='approved')
        rejected=self.payout(row,'reject')
        self.assertEqual(rejected.status_code,200,rejected.content)
        w=Wallet.objects.get(user=self.customer)
        self.assertEqual((w.balance_cents,w.earned_coins,w.reserved_cents),(5000,5000,0))

    def test_restricted_account_cannot_be_dispatched_by_admin(self):
        row=self.withdrawal('approved')
        AccountSanction.objects.create(user=self.customer,actor=self.owner,kind='withdrawals',
                                      reason='Synthetic restriction')
        with patch('core.wallet_v2._payout_create',side_effect=AssertionError('no provider')) as provider:
            denied=self.payout(row,'dispatch')
        self.assertEqual(denied.status_code,403,denied.content)
        self.assertEqual(denied.json()['error'],'feature_restricted')
        provider.assert_not_called()
        row.refresh_from_db();self.assertEqual(row.status,'approved')
        self.assertEqual(Wallet.objects.get(user=self.customer).reserved_cents,1000)

    def test_signed_nowpayments_callback_cannot_credit_unbound_creation(self):
        quote=self.quote()
        invoice=GatewayInvoice.objects.create(quote=quote)
        secret='synthetic-test-secret'
        payload={'order_id':str(quote.pk),'payment_id':'12345','payment_status':'finished',
                 'price_amount':'10','price_currency':'usd','pay_currency':'usdttrc20',
                 'pay_amount':'10','actually_paid':'10'}
        def send():
            raw=json.dumps(payload,separators=(',',':'),sort_keys=True).encode()
            sig=hmac.new(secret.encode(),raw,hashlib.sha512).hexdigest()
            return self.client.post('/api/nowpayments/ipn',raw,content_type='application/json',
                                    HTTP_X_NOWPAYMENTS_SIG=sig)
        with patch.dict('os.environ',{'NOWPAYMENTS_API_KEY':'synthetic-key','NOWPAYMENTS_IPN_SECRET':secret}):
            self.assertEqual(send().status_code,400)
            invoice.refresh_from_db()
            self.assertIsNone(invoice.payment_id);self.assertIsNone(invoice.credited_at)
            self.assertEqual(Wallet.objects.get(user=self.customer).balance_cents,5000)
            # Once the provider response is independently bound, callbacks still
            # reconcile even when the emergency stop blocks new payment creation.
            invoice.payment_id='12345';invoice.status='waiting';invoice.save(update_fields=['payment_id','status'])
            AdminFeature.objects.create(key='payments',enabled=False,reason='Synthetic emergency')
            self.assertEqual(send().status_code,200)
            self.assertEqual(send().status_code,200)
        self.assertEqual(Wallet.objects.get(user=self.customer).balance_cents,6000)

    def test_disputed_or_refunded_credited_topups_are_read_only_review_status(self):
        GatewayInvoice.objects.create(quote=self.quote(),payment_id='45678',
            status='finished',credited_at=timezone.now(),review_required=True)
        StripeCheckout.objects.create(quote=self.quote('stripe'),session_id='cs_test_review',
            status='disputed',credited_at=timezone.now(),review_required=True)
        result=self.get('/api/topups',self.customer)
        self.assertEqual(result.status_code,200,result.content)
        rows=result.json()['items']
        self.assertEqual(len(rows),2)
        self.assertTrue(all(row['status']=='review_required' and row['review_required'] for row in rows))
        self.assertEqual(Wallet.objects.get(user=self.customer).balance_cents,5000)

    def test_finance_admin_as_booking_participant_cannot_bypass_refund_approval(self):
        service=Service.objects.create(owner=self.customer,title='Synthetic service',price_cents=100,
                                      approved=True,active=True)
        booking=Booking.objects.create(buyer=self.finance,service=service,price_cents=100,status='accepted')
        op=FinancialOperation.objects.create(buyer=self.finance,creator=self.customer,kind='booking',
            amount_cents=100,request_key=uuid.uuid4(),reference=str(booking.pk),status='held')
        booking.operation=op;booking.save(update_fields=['operation'])
        Wallet.objects.filter(user=self.finance).update(balance_cents=1000,reserved_cents=100)
        denied=self.post('/api/bookings/'+str(booking.pk),{'action':'refund','reason':'Synthetic refund'},self.finance)
        self.assertEqual(denied.status_code,403,denied.content)
        op.refresh_from_db();booking.refresh_from_db()
        self.assertEqual(op.status,'held');self.assertEqual(booking.status,'accepted')
        self.assertEqual(Wallet.objects.get(user=self.finance).reserved_cents,100)
