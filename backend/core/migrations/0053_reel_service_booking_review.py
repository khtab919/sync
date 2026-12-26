from django.db import migrations, models
import django.db.models.deletion

class Migration(migrations.Migration):
    dependencies = [('core', '0052_merge_message_photo_engagement')]
    operations = [
        migrations.AddField(model_name='service', name='reel_booking_review_digest',
            field=models.CharField(max_length=64, blank=True, default='', editable=False)),
        migrations.AddField(model_name='reel', name='booking_service',
            field=models.ForeignKey(to='core.service', null=True, blank=True,
                on_delete=django.db.models.deletion.SET_NULL, related_name='booking_reels')),
    ]
