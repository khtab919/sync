import json
import os
from unittest.mock import patch
from django.contrib.auth import get_user_model
from django.test import TestCase, override_settings
from .models import Follow, FollowRequest, Profile, UserNotification
from .views import issue_token


@override_settings(SECURE_SSL_REDIRECT=False)
class FollowApprovalTests(TestCase):
    def setUp(self):
        self.users=[get_user_model().objects.create_user(username=n) for n in ("alice","bob","carol")]
        for user in self.users:Profile.objects.create(user=user)
        self.tokens=[issue_token(user) for user in self.users]

    def api(self,index,path,payload=None):
        headers={"HTTP_AUTHORIZATION":"Bearer "+self.tokens[index]}
        if payload is None:return self.client.get(path,**headers)
        return self.client.post(path,json.dumps(payload),content_type="application/json",**headers)

    @patch.dict(os.environ,{"RELAXIA_FOLLOW_APPROVAL_ENABLED":"1"})
    def test_pending_approval_is_recipient_scoped_and_idempotent(self):
        alice,bob,carol=self.users
        path=f"/api/creators/{bob.pk}/follow"
        for _ in range(2):
            result=self.api(0,path,{"enabled":True})
            self.assertEqual(result.status_code,200,result.content)
            self.assertTrue(result.json()["follow_pending"])
            self.assertFalse(result.json()["following"])
        self.assertFalse(Follow.objects.filter(user=alice,creator=bob).exists())
        self.assertEqual(FollowRequest.objects.count(),1)
        self.assertEqual(UserNotification.objects.filter(user=bob,kind="follow_request").count(),1)
        self.assertEqual(self.api(2,f"/api/people/{bob.pk}?kind=requests").status_code,403)
        self.assertEqual(self.api(1,f"/api/people/{bob.pk}?kind=requests").json()["items"][0]["id"],alice.pk)
        self.assertEqual(self.api(2,f"/api/follow-requests/{alice.pk}",{"action":"accept"}).status_code,404)
        for _ in range(2):
            self.assertEqual(self.api(1,f"/api/follow-requests/{alice.pk}",{"action":"accept"}).status_code,200)
        self.assertTrue(Follow.objects.filter(user=alice,creator=bob).exists())
        self.assertFalse(FollowRequest.objects.exists())
        self.assertEqual(UserNotification.objects.filter(user=alice,kind="follow_accepted").count(),1)
        self.assertEqual(self.api(1,f"/api/people/{bob.pk}?kind=followers").json()["items"][0]["id"],alice.pk)

    @patch.dict(os.environ,{"RELAXIA_FOLLOW_APPROVAL_ENABLED":"1"})
    def test_cancel_and_decline(self):
        alice,bob,_=self.users
        path=f"/api/creators/{bob.pk}/follow"
        self.api(0,path,{"enabled":True})
        self.api(0,path,{"enabled":False})
        self.assertFalse(FollowRequest.objects.exists())
        self.api(0,path,{"enabled":True})
        self.assertEqual(self.api(1,f"/api/follow-requests/{alice.pk}",{"action":"decline"}).status_code,200)
        self.assertFalse(FollowRequest.objects.exists())
        self.assertFalse(Follow.objects.exists())
