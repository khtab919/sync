from django.db import migrations, models
from django.db.models import F, Q

def seed_stock(apps, schema_editor):
    Stock = apps.get_model("core", "CoinSaleInventory")
    Stock.objects.using(schema_editor.connection.alias).get_or_create(
        key="relaxia-retail", defaults={"total_units": 1000000},
    )

def unseed_unused_stock(apps, schema_editor):
    Stock = apps.get_model("core", "CoinSaleInventory")
    rows = Stock.objects.using(schema_editor.connection.alias)
    # Undo an unused initial seed only; never drop an allocated inventory.
    if rows.exclude(total_units=1000000, reserved_units=0, issued_units=0).exists():
        raise RuntimeError("Retail inventory is no longer pristine; rollback requires an audited data preservation plan")
    rows.filter(key="relaxia-retail").delete()

class Migration(migrations.Migration):
    dependencies = [("core", "0053_reel_service_booking_review")]
    operations = [
        migrations.CreateModel(
            name="CoinSaleInventory",
            fields=[
                ("key", models.CharField(max_length=32, primary_key=True, default="relaxia-retail", serialize=False, editable=False)),
                ("total_units", models.PositiveBigIntegerField(default=1000000, editable=False)),
                ("reserved_units", models.PositiveBigIntegerField(default=0, editable=False)),
                ("issued_units", models.PositiveBigIntegerField(default=0, editable=False)),
            ],
            options={"constraints":[
                models.CheckConstraint(condition=Q(key="relaxia-retail"), name="coin_sale_single_stock"),
                models.CheckConstraint(condition=Q(total_units__gte=F("reserved_units")+F("issued_units")), name="coin_sale_stock_not_overallocated"),
            ]},
        ),
        # Reverse only an unused, unchanged initial seed.
        migrations.RunPython(seed_stock, unseed_unused_stock),
    ]
