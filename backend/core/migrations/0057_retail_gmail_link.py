from django.db import migrations, models


class Migration(migrations.Migration):
    dependencies = [("core","0056_merge_retail_gateway")]
    operations = [migrations.CreateModel(name="RetailGmailLink",fields=[
        ("sender", models.EmailField(max_length=254,primary_key=True,serialize=False)),
        ("encrypted", models.TextField(editable=False)),
    ])]
