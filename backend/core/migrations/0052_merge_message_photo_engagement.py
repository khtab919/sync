"""Merge the independently tested, additive first-contact and photo tables."""
from django.db import migrations

class Migration(migrations.Migration):
    dependencies = [
        ("core", "0051_message_requests"),
        ("core", "0051_photo_like"),
    ]
    operations = []
