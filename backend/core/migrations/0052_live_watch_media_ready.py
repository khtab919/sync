from django.db import migrations, models

class Migration(migrations.Migration):
    dependencies = [('core', '0051_ad_reward_attempt')]
    operations = [
        migrations.AddField(
            model_name='livebroadcast',
            name='watch_media_ready',
            field=models.BooleanField(default=False),
        ),
    ]
