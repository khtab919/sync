from django.contrib.auth import get_user_model
from django.test import TestCase, override_settings
from .models import Profile, Wallet, UserNotification
from .admin_test_support import issue_token
from .public_name import public_label, public_name
from .public_presence import public_presence
from .views import profile_json

@override_settings(SECURE_SSL_REDIRECT=False)
class PublicAccountNameTests(TestCase):
    def setUp(self):
        self.viewer=get_user_model().objects.create_user("reader", email="reader@example.test")
        self.member=get_user_model().objects.create_user("member_0123456789abcdef", email="member@example.test", password="SyntheticPass!97")
        for user in (self.viewer,self.member):
            Profile.objects.create(user=user,display_name=user.username)
            Wallet.objects.create(user=user)
        self.token=issue_token(self.viewer)
        self.pid=self.member.profile.public_id

    def get(self, path, query=None):
        return self.client.get(path,query or {},HTTP_AUTHORIZATION="Bearer "+self.token)

    def test_canonical_real_id_fallback_and_private_handle_preserved(self):
        self.assertEqual(public_name(self.member),"ID: "+self.pid)
        self.assertEqual(public_presence(self.member)["name"],"ID: "+self.pid)
        peer=profile_json(self.member,self.viewer)
        self.assertEqual(peer["username"],"")
        self.assertEqual(peer["display_name"],"ID: "+self.pid)
        self.assertEqual(profile_json(self.member,self.member)["username"],self.member.username)
        self.member.refresh_from_db()
        self.assertEqual(self.member.username,"member_0123456789abcdef")
        self.assertEqual(self.member.profile.display_name,self.member.username)
        self.assertTrue(self.member.check_password("SyntheticPass!97"))
        self.assertEqual(Wallet.objects.filter(user=self.member).count(),1)

    def test_search_uses_existing_public_id_and_real_display_name(self):
        self.assertEqual(self.get("/api/accounts/search",{"q":"member_0123456789abcdef"}).json()["items"],[])
        items=self.get("/api/accounts/search",{"q":self.pid}).json()["items"]
        self.assertEqual([i["id"] for i in items],[self.member.pk])
        Profile.objects.filter(user=self.member).update(display_name="نور تجريبي")
        items=self.get("/api/accounts/search",{"q":"نور"}).json()["items"]
        self.assertEqual(items[0]["display_name"],"نور تجريبي")

    def test_historical_follow_notice_read_projection_does_not_edit_storage(self):
        notice=UserNotification.objects.create(user=self.viewer,kind="follow",title="متابع جديد",body=self.member.username,reference=str(self.member.pk))
        items=self.get("/api/notifications").json()["items"]
        self.assertEqual(items[0]["body"],"ID: "+self.pid)
        notice.refresh_from_db()
        self.assertEqual(notice.body,self.member.username)

    def test_neutral_fallback_and_real_names(self):
        self.assertEqual(public_label("@member_0123456789ABCDEF","12345"),"ID: 12345")
        self.assertEqual(public_label("",""),"مستخدم Relaxia")
        self.assertEqual(public_label("","123"),"مستخدم Relaxia")
        self.assertEqual(public_label("نور","12345"),"نور")
