import json, uuid
from unittest import skipUnless
from unittest.mock import patch
from concurrent.futures import ThreadPoolExecutor
from django.test import Client, TestCase, TransactionTestCase, override_settings
from django.db import connection, connections, close_old_connections
from django.contrib.auth import get_user_model
from .models import Profile, Wallet, Message, MessageRequest, PushDevice, PushDelivery, UserBlock, UploadedMedia
from .views import issue_token

@override_settings(SECURE_SSL_REDIRECT=False,PASSWORD_HASHERS=['django.contrib.auth.hashers.MD5PasswordHasher'])
class MessageRequestTests(TestCase):
    def setUp(self):
        self.users=[]
        for i in range(3):
            u=get_user_model().objects.create_user('requestsynthetic'+str(i),password='synthetic-only')
            Profile.objects.create(user=u)
            Wallet.objects.create(user=u,balance_cents=1000)
            self.users.append(u)
        self.a,self.b,self.c=self.users
        self.tokens={u.pk:issue_token(u) for u in self.users}
        self.flag=patch.dict('os.environ',{'RELAXIA_MESSAGE_REQUESTS_ENABLED':'1'})
        self.flag.start();self.addCleanup(self.flag.stop)
        PushDevice.objects.create(user=self.b,token='synthetic-request-device-00000000000000')
    def get(self,path,user):return self.client.get(path,HTTP_AUTHORIZATION='Bearer '+self.tokens[user.pk])
    def post(self,path,user,body):return self.client.post(path,json.dumps(body),content_type='application/json',HTTP_AUTHORIZATION='Bearer '+self.tokens[user.pk])
    def send(self,a,b,body=None,key=None,**extra):
        return self.post(f'/api/messages/{b.pk}',a,{'body':body or 'synthetic text','client_key':key or str(uuid.uuid4()),**extra})
    def decision(self,user,peer,action):
        return self.post(f'/api/messages/{peer.pk}/request',user,{'action':action})
    def state(self,user,peer):return self.get(f'/api/messages/{peer.pk}',user).json()['request']
    def test_limit_retries_and_quiet_inbox(self):
        key=str(uuid.uuid4())
        first=self.send(self.a,self.b,key=key)
        self.assertEqual(first.status_code,201,first.content)
        self.assertEqual(self.send(self.a,self.b,key=key).status_code,200)
        for _ in range(2):self.assertEqual(self.send(self.a,self.b).status_code,201)
        self.assertEqual(self.send(self.a,self.b).json()['error'],'message_request_waiting')
        self.assertEqual(Message.objects.count(),3)
        self.assertEqual(MessageRequest.objects.get().sent_count,3)
        self.assertEqual(PushDelivery.objects.count(),0)
        self.assertEqual(self.get('/api/delivery/incoming',self.b).json()['items'],[])
        self.assertEqual(self.get('/api/conversations?inbox=main',self.b).json()['items'],[])
        r=self.get('/api/conversations?inbox=requests',self.b).json()
        self.assertEqual(r['requests_unread'],3);self.assertEqual(r['items'][0]['id'],self.a.pk)
        self.assertEqual(self.get('/api/message-requests/count',self.b).json()['requests_unread'],3)
        self.assertEqual(self.get('/api/message-requests/count',self.c).json()['requests_unread'],0)
        self.assertEqual(self.get('/api/conversations?inbox=main',self.a).json()['items'][0]['id'],self.b.pk)
        self.assertEqual(self.get('/api/conversations?inbox=requests',self.c).json()['items'],[])
        self.assertEqual(self.state(self.a,self.b),{'state':'waiting','remaining':0,'can_send':False})
        self.assertEqual(self.decision(self.a,self.b,'accept').status_code,404)
        self.assertEqual(self.decision(self.c,self.a,'accept').status_code,404)
        self.assertEqual(self.decision(self.b,self.a,'accept').status_code,200)
        self.assertEqual(self.decision(self.b,self.a,'accept').status_code,200)
        self.assertEqual(self.send(self.a,self.b).status_code,201)
        self.assertEqual(PushDelivery.objects.count(),1)
        self.assertEqual(len(self.get('/api/conversations?inbox=main',self.b).json()['items']),1)
    def test_reply_accepts_only_if_send_commits_and_read_does_not(self):
        message=self.send(self.a,self.b).json()
        self.assertEqual(self.post(f'/api/messages/{self.a.pk}/read',self.b,{'ids':[message['id']]}).status_code,200)
        self.assertEqual(self.state(self.a,self.b)['state'],'waiting')
        self.assertEqual(self.get('/api/conversations?inbox=requests',self.b).json()['requests_unread'],0)
        self.assertEqual(self.send(self.b,self.a,reply_to=999999).status_code,400)
        self.assertEqual(self.state(self.a,self.b)['state'],'waiting')
        self.assertEqual(self.send(self.b,self.a,reply_to=message['id']).status_code,201)
        self.assertEqual(self.state(self.a,self.b)['state'],'established')
        for _ in range(5):self.assertEqual(self.send(self.a,self.b).status_code,201)
    def test_ignore_decline_block_and_soft_delete_no_reset(self):
        first=self.send(self.a,self.b).json()
        self.assertEqual(self.decision(self.b,self.a,'ignore').status_code,200)
        self.assertEqual(self.get('/api/conversations?inbox=requests',self.b).json()['items'],[])
        self.assertEqual(self.get('/api/conversations?inbox=ignored',self.b).json()['items'][0]['id'],self.a.pk)
        self.assertEqual(self.post(f"/api/messages/{first['id']}/action",self.a,{'action':'delete'}).status_code,200)
        for _ in range(2):self.assertEqual(self.send(self.a,self.b).status_code,201)
        self.assertEqual(self.send(self.a,self.b).status_code,409)
        self.assertEqual(self.decision(self.b,self.a,'decline').status_code,200)
        self.assertEqual(self.send(self.a,self.b).json()['error'],'recipient_unavailable')
        self.assertEqual(self.decision(self.b,self.a,'block').status_code,200)
        self.assertTrue(UserBlock.objects.filter(user=self.b,blocked=self.a).exists())
        self.assertEqual(Message.objects.count(),3)
        self.assertEqual(PushDelivery.objects.count(),0)
    def test_legacy_and_flag_off_are_not_retroactively_limited(self):
        with patch.dict('os.environ',{'RELAXIA_MESSAGE_REQUESTS_ENABLED':'0'}):
            for _ in range(4):self.assertEqual(self.send(self.a,self.b).status_code,201)
        for _ in range(5):self.assertEqual(self.send(self.a,self.b).status_code,201)
        self.assertFalse(MessageRequest.objects.exists())
        self.assertEqual(len(self.get('/api/conversations?inbox=main',self.b).json()['items']),1)
    def test_real_pending_request_suppresses_expired_call_notice(self):
        from datetime import timedelta
        from django.utils import timezone
        from .models import InternalCall, UserNotification
        from .calling import expire_calls
        self.assertEqual(self.send(self.a,self.b).status_code,201)
        row=InternalCall.objects.create(caller=self.a,callee=self.b,mode="audio")
        InternalCall.objects.filter(pk=row.pk).update(created_at=timezone.now()-timedelta(seconds=70))
        expire_calls();row.refresh_from_db()
        self.assertEqual(row.status,"missed")
        self.assertFalse(UserNotification.objects.filter(user=self.b,kind="missed_call").exists())

    def test_attachment_cap_and_call_gate(self):
        for _ in range(3):self.assertEqual(self.send(self.a,self.b).status_code,201)
        # Valid owned media cannot create a fourth message or charge.
        media=UploadedMedia.objects.create(owner=self.a,purpose='chat_image',mime='image/png',file='synthetic.png',size=1)
        r=self.send(self.a,self.b,attachment_id=str(media.pk))
        self.assertEqual(r.json()['error'],'message_request_waiting')
        with patch('core.calling.available',return_value=True):
            r=self.post('/api/calls',self.a,{'peer_id':self.b.pk,'mode':'audio'})
        self.assertEqual(r.json()['error'],'message_request_waiting')
        self.assertEqual(Message.objects.count(),3)
    def test_paid_contact_rejection_rolls_back_charge_and_request_allowance(self):
        p=self.b.profile;p.chat_price_cents=100;p.save(update_fields=['chat_price_cents'])
        for _ in range(3):self.assertEqual(self.send(self.a,self.b,price_consent=100).status_code,201)
        wallet=Wallet.objects.get(user=self.a);balance=wallet.balance_cents
        self.assertEqual(self.send(self.a,self.b,price_consent=100).json()['error'],'message_request_waiting')
        wallet.refresh_from_db();self.assertEqual(wallet.balance_cents,balance)
        self.assertEqual(Message.objects.count(),3)
    def test_failed_first_payment_does_not_create_request(self):
        p=self.b.profile;p.chat_price_cents=100;p.save(update_fields=['chat_price_cents'])
        Wallet.objects.filter(user=self.a).update(balance_cents=0)
        r=self.send(self.a,self.b,price_consent=100)
        self.assertNotEqual(r.status_code,201);self.assertFalse(MessageRequest.objects.exists());self.assertFalse(Message.objects.exists())

@skipUnless(connection.vendor=='postgresql','Requires actual PostgreSQL row locks')
@override_settings(SECURE_SSL_REDIRECT=False,PASSWORD_HASHERS=['django.contrib.auth.hashers.MD5PasswordHasher'])
class MessageRequestConcurrencyTests(TransactionTestCase):
    def test_parallel_first_messages_cannot_exceed_three(self):
        a=get_user_model().objects.create_user('requestparallel_a',password='synthetic-only')
        b=get_user_model().objects.create_user('requestparallel_b',password='synthetic-only')
        for u in (a,b):Profile.objects.create(user=u);Wallet.objects.create(user=u)
        token=issue_token(a)
        def run(i):
            close_old_connections()
            try:
                return Client().post(f'/api/messages/{b.pk}',json.dumps({'body':str(i),'client_key':str(uuid.uuid4())}),content_type='application/json',HTTP_AUTHORIZATION='Bearer '+token).status_code
            finally:connections.close_all()
        with patch.dict('os.environ',{'RELAXIA_MESSAGE_REQUESTS_ENABLED':'1'}):
            with ThreadPoolExecutor(max_workers=6) as pool:results=list(pool.map(run,range(8)))
        self.assertEqual(results.count(201),3);self.assertEqual(results.count(409),5)
        self.assertEqual(Message.objects.count(),3);self.assertEqual(MessageRequest.objects.get().sent_count,3)
