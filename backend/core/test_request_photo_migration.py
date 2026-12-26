"""Disposable database upgrade rehearsal; never run against production."""
from django.db import IntegrityError, connection, transaction
from django.db.migrations.executor import MigrationExecutor
from django.test import TransactionTestCase

BASE=("core","0050_merge_publication")
TARGET=("core","0052_merge_message_photo_engagement")

class RequestPhotoMigrationPreservationTests(TransactionTestCase):
    def test_forward_from_actual_production_leaf_preserves_existing_data(self):
        # Django test runner provides an isolated DB. This reversible setup drops
        # only new empty test tables; never run this on a deployed database.
        executor=MigrationExecutor(connection)
        executor.migrate([BASE])
        old=executor.loader.project_state([BASE]).apps
        User=old.get_model("auth","User")
        Profile=old.get_model("core","Profile")
        Wallet=old.get_model("core","Wallet")
        Message=old.get_model("core","Message")
        Post=old.get_model("core","PaidPost")
        Media=old.get_model("core","UploadedMedia")
        Comment=old.get_model("core","PublicationComment")
        try:
            a=User.objects.create(username="migration_fixture_a",password="!synthetic-only",is_active=True)
            b=User.objects.create(username="migration_fixture_b",password="!synthetic-only",is_active=True)
            Profile.objects.create(user_id=a.pk,public_id="45891",display_name="Migration A")
            Profile.objects.create(user_id=b.pk,public_id="45892",display_name="Migration B")
            Wallet.objects.create(user_id=a.pk,balance_cents=2199,reserved_cents=100,earned_coins=450)
            Wallet.objects.create(user_id=b.pk,balance_cents=500)
            message=Message.objects.create(sender_id=a.pk,recipient_id=b.pk,body="synthetic migration history")
            media=Media.objects.create(owner_id=a.pk,purpose="paid_photo",mime="image/jpeg",size=64,file="synthetic-fixture/photo.jpg")
            preview=Media.objects.create(owner_id=a.pk,purpose="paid_preview",mime="image/jpeg",size=16,file="synthetic-fixture/preview.jpg")
            post=Post.objects.create(owner_id=a.pk,media_id=media.pk,preview_id=preview.pk,caption="review photo",price_cents=100,owner_only=True)
            comment=Comment.objects.create(kind="photo",item_id=post.pk,user_id=b.pk,body="synthetic retained")
            executor=MigrationExecutor(connection);executor.migrate([TARGET])
            new=executor.loader.project_state([TARGET]).apps
            self.assertEqual(new.get_model("auth","User").objects.get(pk=a.pk).password,"!synthetic-only")
            self.assertEqual(new.get_model("core","Profile").objects.get(user_id=a.pk).public_id,"45891")
            wallet=new.get_model("core","Wallet").objects.get(user_id=a.pk)
            self.assertEqual((wallet.balance_cents,wallet.reserved_cents,wallet.earned_coins),(2199,100,450))
            self.assertEqual(new.get_model("core","Message").objects.get(pk=message.pk).body,"synthetic migration history")
            p=new.get_model("core","PaidPost").objects.get(pk=post.pk)
            self.assertEqual((p.media_id,p.preview_id,p.price_cents,p.owner_only),(media.pk,preview.pk,100,True))
            self.assertEqual(new.get_model("core","UploadedMedia").objects.get(pk=media.pk).file.name,"synthetic-fixture/photo.jpg")
            self.assertEqual(new.get_model("core","PublicationComment").objects.get(pk=comment.pk).body,"synthetic retained")
            Request=new.get_model("core","MessageRequest");Like=new.get_model("core","PhotoLike")
            self.assertFalse(Request.objects.exists());self.assertFalse(Like.objects.exists())
            low,high=sorted((a.pk,b.pk))
            Request.objects.create(low_id=low,high_id=high,initiator_is_low=True,sent_count=3)
            with self.assertRaises(IntegrityError), transaction.atomic():
                Request.objects.create(low_id=low,high_id=high,initiator_is_low=False,sent_count=0)
            with self.assertRaises(IntegrityError), transaction.atomic():
                Request.objects.create(low_id=high,high_id=low,initiator_is_low=False,sent_count=4)
            Like.objects.create(user_id=b.pk,post_id=post.pk)
            with self.assertRaises(IntegrityError), transaction.atomic():
                Like.objects.create(user_id=b.pk,post_id=post.pk)
        finally:
            # Ensure test database has complete graph for subsequent tests.
            MigrationExecutor(connection).migrate([TARGET])
