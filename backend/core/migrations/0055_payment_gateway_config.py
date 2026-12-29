from django.conf import settings
from django.db import migrations, models
import django.db.models.deletion


class Migration(migrations.Migration):
    dependencies = [("core", "0054_followrequest"), migrations.swappable_dependency(settings.AUTH_USER_MODEL)]
    operations = [migrations.CreateModel(name="PaymentGatewayConfig", fields=[
        ("provider", models.CharField(max_length=24, primary_key=True, serialize=False)),
        ("ciphertext", models.TextField(blank=True, editable=False)),
        ("enabled", models.BooleanField(default=False)),
        ("updated_at", models.DateTimeField(auto_now=True)),
        ("updated_by", models.ForeignKey(editable=False, null=True, on_delete=django.db.models.deletion.PROTECT, to=settings.AUTH_USER_MODEL)),
    ])]
