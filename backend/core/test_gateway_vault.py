import json
import os
from unittest.mock import patch
from cryptography.fernet import Fernet
from django.contrib.auth import get_user_model
from django.test import TestCase, override_settings
from .models import PaymentGatewayConfig, AdminEvent
from .views import issue_token
from .gateway_vault import secret, provider_enabled


@override_settings(SECURE_SSL_REDIRECT=False)
class PaymentVaultTests(TestCase):
    def setUp(self):
        self.owner=get_user_model().objects.create_superuser(username="merchant",email="owner@example.test",password="test-only-password!")
        self.other=get_user_model().objects.create_user(username="other")
        self.tokens=[issue_token(self.owner),issue_token(self.other)]
        self.env=patch.dict(os.environ,{"RELAXIA_PAYMENT_ADMIN_CONFIG_ENABLED":"1",
            "RELAXIA_PAYMENT_VAULT_KEY":Fernet.generate_key().decode(),"STRIPE_SECRET_KEY":"",
            "STRIPE_WEBHOOK_SECRET":"","STRIPE_ENABLED":"0"})
        self.env.start();self.addCleanup(self.env.stop)

    def request(self,p=None,index=0):
        headers={"HTTP_AUTHORIZATION":"Bearer "+self.tokens[index]}
        path="/api/admin/control/payment-gateways"
        if p is None:return self.client.get(path,**headers)
        return self.client.post(path,json.dumps(p),content_type="application/json",**headers)

    def test_write_only_vault_and_grants(self):
        self.assertEqual(self.request(index=1).status_code,403)
        key="sk_live_synthetic_fixture"
        webhook="whsec_synthetic_fixture"
        body={"provider":"stripe","enabled":True,"password":"test-only-password!",
              "credentials":{"STRIPE_SECRET_KEY":key,"STRIPE_WEBHOOK_SECRET":webhook}}
        result=self.request(body)
        self.assertEqual(result.status_code,200,result.content)
        self.assertNotIn(key,result.content.decode())
        self.assertNotIn(webhook,result.content.decode())
        stored=PaymentGatewayConfig.objects.get(provider="stripe").ciphertext
        self.assertNotIn(key,stored);self.assertNotIn(webhook,stored)
        self.assertEqual(secret("STRIPE_SECRET_KEY"),key)
        self.assertTrue(provider_enabled("stripe"))
        self.assertNotIn(key,str(list(AdminEvent.objects.values())))
        self.assertNotIn(webhook,self.request().content.decode())
        result=self.request({"provider":"stripe","enabled":False,"password":"test-only-password!"})
        self.assertEqual(result.status_code,200)
        self.assertFalse(provider_enabled("stripe"))
        self.assertEqual(secret("STRIPE_WEBHOOK_SECRET"),webhook)

    def test_wrong_password_and_test_mode_rejected(self):
        payload={"provider":"stripe","enabled":True,"password":"bad",
                 "credentials":{"STRIPE_SECRET_KEY":"sk_test_synthetic_fixture","STRIPE_WEBHOOK_SECRET":"whsec_synthetic_fixture"}}
        self.assertEqual(self.request(payload).status_code,403)
        payload["password"]="test-only-password!"
        self.assertEqual(self.request(payload).status_code,400)
        self.assertFalse(PaymentGatewayConfig.objects.exists())
