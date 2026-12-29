from django.contrib.auth import get_user_model
from django.test import Client, TestCase, override_settings
from .models import Profile, Wallet, SessionToken

@override_settings(SECURE_SSL_REDIRECT=False, RELAXIA_REGISTRATION_PAUSED=True)
class RegistrationPauseTests(TestCase):
    def setUp(self):
        self.user=get_user_model().objects.create_user("existing_fixture","existing@example.invalid","Synthetic-Only!832")
        Profile.objects.create(user=self.user)
        Wallet.objects.create(user=self.user,balance_cents=123)
        self.payload={"display_name":"Fixture New","gender":"female","email":"new@example.invalid","password":"Synthetic-Only!832","adult_confirmed":True,"accept_non_explicit_policy":True}
    def totals(self):
        return (get_user_model().objects.count(),Profile.objects.count(),Wallet.objects.count(),SessionToken.objects.count())
    def test_paused_signup_denies_before_validation_and_keeps_existing_login(self):
        before=self.totals()
        for payload in (self.payload,{}):
            response=self.client.post("/api/register",payload,content_type="application/json")
            self.assertEqual(response.status_code,503)
            self.assertEqual(response.json()["error"],"registration_paused")
            self.assertIn("متوقف مؤقتًا",response.json()["message"])
            self.assertEqual(self.totals(),before)
        response=self.client.post("/api/login",{"email":self.user.email,"password":"Synthetic-Only!832"},content_type="application/json")
        self.assertEqual(response.status_code,200)
        token=response.json()["token"]
        self.assertEqual(self.client.get("/api/me",HTTP_AUTHORIZATION="Bearer "+token).status_code,200)
        self.assertEqual(self.client.post("/api/logout",{},content_type="application/json",HTTP_AUTHORIZATION="Bearer "+token).status_code,200)
        self.assertEqual(self.totals(),before)
        self.assertEqual(Wallet.objects.get(user=self.user).balance_cents,123)

    @override_settings(RELAXIA_REGISTRATION_PAUSED=False)
    def test_explicit_reopen_restores_existing_registration_flow(self):
        response=self.client.post("/api/register",self.payload,content_type="application/json")
        self.assertEqual(response.status_code,201)
        user=get_user_model().objects.get(email=self.payload["email"])
        self.assertTrue(Profile.objects.filter(user=user).exists())
        self.assertTrue(Wallet.objects.filter(user=user).exists())
