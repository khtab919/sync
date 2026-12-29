from django.contrib.auth import get_user_model
from django.test import Client, TestCase, override_settings
from .models import Follow, Profile, UserBlock
from .views import issue_token

@override_settings(SECURE_SSL_REDIRECT=False)
class FollowListCompatibilityTests(TestCase):
    def user(self, name):
        u=get_user_model().objects.create_user(username=name)
        Profile.objects.get_or_create(user=u, defaults={"display_name":name})
        return u
    def setUp(self):
        self.owner=self.user("owner-follow-compat")
        self.friend=self.user("friend-follow-compat")
        self.other=self.user("other-follow-compat")
        Follow.objects.create(user=self.friend,creator=self.owner)
        Follow.objects.create(user=self.owner,creator=self.other)
        self.client=Client(HTTP_AUTHORIZATION="Bearer "+issue_token(self.owner))
        self.path=f"/api/people/{self.owner.pk}"
    def test_followers_and_following(self):
        for kind,expected in (("followers",self.friend),("following",self.other)):
            r=self.client.get(self.path,{"kind":kind})
            self.assertEqual(r.status_code,200)
            data=r.json()
            self.assertEqual([item["id"] for item in data["items"]],[expected.pk])
            self.assertEqual(data["items"][0]["public_id"],expected.profile.public_id)
            self.assertNotIn("email",data["items"][0])
            self.assertEqual(r["Cache-Control"],"private, no-store")
        self.assertEqual(Follow.objects.count(),2)
    def test_unauthenticated_denied(self):
        self.assertEqual(Client().get(self.path).status_code,401)
    def test_invalid_cursor_and_kind(self):
        for query in ({"after":"-1"},{"after":"x"},{"after":"1"*20},{"kind":"private"}):
            self.assertEqual(self.client.get(self.path,query).status_code,400)
    def test_blocked_peer_excluded(self):
        UserBlock.objects.create(user=self.friend,blocked=self.owner)
        self.assertEqual(self.client.get(self.path,{"kind":"followers"}).json()["items"],[])
    def test_requests_disabled_and_private(self):
        self.assertEqual(self.client.get(self.path,{"kind":"requests"}).json(),{"items":[],"next":None,"requests_enabled":False})
        self.assertEqual(self.client.get(f"/api/people/{self.friend.pk}",{"kind":"requests"}).status_code,403)
    def test_bounded_pagination(self):
        for i in range(30):
            Follow.objects.create(user=self.user(f"page-follower-{i}"),creator=self.owner)
        first=self.client.get(self.path).json()
        self.assertEqual(len(first["items"]),30)
        self.assertTrue(first["next"])
        second=self.client.get(self.path,{"after":first["next"]}).json()
        self.assertEqual(len(second["items"]),1)
        self.assertFalse(second["next"])
        self.assertEqual(len({x["id"] for x in first["items"]+second["items"]}),31)
