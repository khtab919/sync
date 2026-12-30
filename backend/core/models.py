import uuid
from django.conf import settings
from django.db import models
from django.db.models import Q
from django.utils import timezone

class IdentityRegistry(models.Model):
    id=models.PositiveSmallIntegerField(primary_key=True,default=1)

class Profile(models.Model):
    from .identity import allocate_public_id
    public_id=models.CharField(max_length=5,unique=True,default=allocate_public_id)
    class Meta:
        constraints=[models.CheckConstraint(condition=Q(gender__isnull=True)|Q(gender__in=['male','female']),name='profile_valid_gender'),models.CheckConstraint(condition=Q(public_id__regex=r'^[1-9][0-9]{4}$'),name='profile_public_id_five_digits')]
    user = models.OneToOneField(settings.AUTH_USER_MODEL, on_delete=models.CASCADE)
    date_of_birth = models.DateField(null=True, blank=True)
    policy_version = models.CharField(max_length=32, default='2026-11-06')
    policy_accepted_at = models.DateTimeField(auto_now_add=True)
    gender = models.CharField(max_length=6, choices=[("male", "ذكر"), ("female", "أنثى")], null=True, blank=True)
    publishing_allowed = models.BooleanField(default=True)
    creator = models.BooleanField(default=False)
    identity_verified = models.BooleanField(default=False)
    chat_price_cents = models.PositiveIntegerField(default=0)
    bio = models.CharField(max_length=300, blank=True)
    display_name = models.CharField(max_length=100, blank=True)
    frame_choice_explicit = models.BooleanField(default=False)
    selected_frame = models.PositiveSmallIntegerField(default=0)
    avatar_url = models.URLField(max_length=500, blank=True)
    last_active_at = models.DateTimeField(null=True, blank=True)
    broadcast_allowed=models.BooleanField(default=True)
    legacy_frames=models.BooleanField(default=False)

class Service(models.Model):
    # Empty means no moderator-verified nonsexual booking eligibility.
    reel_booking_review_digest = models.CharField(max_length=64, blank=True, default="", editable=False)
    publish_key=models.UUIDField(null=True,blank=True,unique=True)
    owner_only=models.BooleanField(default=False)
    comments_allowed=models.BooleanField(default=True)
    duration_minutes=models.PositiveIntegerField(default=30)
    terms=models.CharField(max_length=600,blank=True)
    image = models.ForeignKey("UploadedMedia", null=True, blank=True, on_delete=models.PROTECT)
    owner = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT)
    title = models.CharField(max_length=150)
    description = models.TextField(max_length=600)
    price_cents = models.PositiveIntegerField()
    image_url = models.URLField(max_length=500, blank=True)
    category = models.CharField(max_length=30, default='خدمة', choices=[('خدمة', 'خدمة'), ('جلسة', 'جلسة'), ('منتج', 'منتج')])
    approved = models.BooleanField(default=False)
    active = models.BooleanField(default=True)
    created_at = models.DateTimeField(auto_now_add=True)

class Booking(models.Model):
    class Meta:
        constraints=[models.UniqueConstraint(fields=["buyer","request_key"],name="unique_booking_request")]
    operation=models.OneToOneField("FinancialOperation",null=True,blank=True,on_delete=models.PROTECT)
    request_key=models.UUIDField(null=True,blank=True)
    terms_snapshot=models.CharField(max_length=600,blank=True)
    duration_minutes=models.PositiveIntegerField(default=30)
    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    buyer = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT)
    service = models.ForeignKey(Service, on_delete=models.PROTECT)
    price_cents = models.PositiveIntegerField()
    status = models.CharField(max_length=32, default='awaiting_payment', editable=False)
    created_at = models.DateTimeField(auto_now_add=True)

class Wallet(models.Model):
    user = models.OneToOneField(settings.AUTH_USER_MODEL, on_delete=models.PROTECT)
    balance_cents = models.BigIntegerField(default=0, editable=False)
    reserved_cents = models.BigIntegerField(default=0, editable=False)
    earned_coins = models.PositiveBigIntegerField(default=0, editable=False)

    def save(self, *args, **kwargs):
        fields = kwargs.get("update_fields")
        if fields is None or "balance_cents" in fields:
            self.earned_coins = min(self.earned_coins, self.balance_cents)
            if fields is not None:
                kwargs["update_fields"] = set(fields) | {"earned_coins"}
        return super().save(*args, **kwargs)

    def withdrawable(self):
        pending = Withdrawal.objects.filter(user_id=self.user_id).exclude(
            status__in=("paid", "rejected")
        ).aggregate(total=models.Sum("amount_cents"))["total"] or 0
        return max(0, min(self.earned_coins-pending, self.balance_cents-self.reserved_cents))

    class Meta:
        constraints = [models.CheckConstraint(condition=Q(balance_cents__gte=0) & Q(reserved_cents__gte=0) & Q(balance_cents__gte=models.F('reserved_cents')), name='wallet_valid_balance')]

class Withdrawal(models.Model):
    payout_reference=models.CharField(max_length=300,blank=True)
    processed_at=models.DateTimeField(null=True,blank=True)
    network=models.CharField(max_length=16,default='legacy')
    reviewed_by=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,
        null=True,blank=True,related_name='reviewed_withdrawals')
    reviewed_at=models.DateTimeField(null=True,blank=True)
    provider_batch_id=models.CharField(max_length=64,null=True,blank=True,unique=True)
    provider_withdrawal_id=models.CharField(max_length=64,null=True,blank=True,unique=True)
    provider_status=models.CharField(max_length=32,blank=True)
    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT)
    amount_cents = models.PositiveIntegerField()
    destination = models.CharField(max_length=300)
    request_key = models.UUIDField()
    status = models.CharField(max_length=32, default='pending', editable=False)
    created_at = models.DateTimeField(auto_now_add=True)
    class Meta:
        constraints = [models.UniqueConstraint(fields=['user', 'request_key'], name='unique_withdrawal_request')]

class UserNotification(models.Model):
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,related_name='relaxia_notices')
    kind=models.CharField(max_length=32,default='wallet')
    title=models.CharField(max_length=120)
    body=models.CharField(max_length=500)
    reference=models.CharField(max_length=100,blank=True)
    read_at=models.DateTimeField(null=True,blank=True)
    created_at=models.DateTimeField(auto_now_add=True)

    class Meta:
        indexes=[models.Index(fields=['user','-created_at'],name='user_notice_recent')]


class Message(models.Model):
    reply_to=models.ForeignKey("self",null=True,blank=True,on_delete=models.PROTECT)
    deleted_at=models.DateTimeField(null=True,blank=True)
    client_key = models.UUIDField(null=True, blank=True)
    delivered_at = models.DateTimeField(null=True, blank=True)
    read_at = models.DateTimeField(null=True, blank=True)
    media_price_cents = models.PositiveIntegerField(default=0)
    class Meta:
        constraints = [models.UniqueConstraint(fields=['sender','client_key'], name='unique_message_client_key')]
        indexes=[models.Index(fields=['sender','recipient','-id']),models.Index(fields=['recipient','delivered_at','id'])]

    call = models.OneToOneField("InternalCall", null=True, blank=True, on_delete=models.PROTECT)
    attachment = models.OneToOneField("UploadedMedia", null=True, blank=True, on_delete=models.PROTECT)
    call_url = models.URLField(blank=True)
    sender = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT, related_name='sent_messages')
    recipient = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT, related_name='received_messages')
    body = models.CharField(max_length=2000)
    created_at = models.DateTimeField(auto_now_add=True)

class MessageRequest(models.Model):
    low=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,related_name="+")
    high=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,related_name="+")
    initiator_is_low=models.BooleanField()
    state=models.CharField(max_length=12,choices=[("pending","Pending"),("accepted","Accepted"),("ignored","Ignored"),("declined","Declined")],default="pending")
    sent_count=models.PositiveSmallIntegerField(default=0)
    created_at=models.DateTimeField(auto_now_add=True)
    decided_at=models.DateTimeField(null=True,blank=True)
    class Meta:
        constraints=[
            models.UniqueConstraint(fields=["low","high"],name="message_request_unique_pair"),
            models.CheckConstraint(condition=Q(low_id__lt=models.F("high_id")),name="message_request_ordered_pair"),
            models.CheckConstraint(condition=Q(sent_count__gte=0,sent_count__lte=3),name="message_request_lifetime_cap"),
            models.CheckConstraint(condition=Q(state__in=["pending","accepted","ignored","declined"]),name="message_request_valid_state"),
        ]
        indexes=[models.Index(fields=["low","state"],name="message_request_low_state"),models.Index(fields=["high","state"],name="message_request_high_state")]


class Reel(models.Model):
    booking_service = models.ForeignKey("Service", null=True, blank=True, on_delete=models.SET_NULL, related_name="booking_reels")
    owner_only=models.BooleanField(default=False)
    comments_allowed=models.BooleanField(default=True)
    caption=models.CharField(max_length=500,blank=True)
    media = models.OneToOneField("UploadedMedia", null=True, blank=True, on_delete=models.PROTECT)
    owner = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT)
    video_url = models.URLField(max_length=500)
    price_cents = models.PositiveIntegerField(default=0)
    preview = models.ForeignKey("UploadedMedia",null=True,blank=True,on_delete=models.PROTECT,related_name="reel_previews")
    active = models.BooleanField(default=True)
    approved = models.BooleanField(default=False)
    created_at = models.DateTimeField(auto_now_add=True)


class PublicationComment(models.Model):
    kind=models.CharField(max_length=10)
    item_id=models.PositiveBigIntegerField()
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.CASCADE)
    body=models.CharField(max_length=500)
    created_at=models.DateTimeField(auto_now_add=True)

class PaidPost(models.Model):
    owner_only=models.BooleanField(default=False)
    comments_allowed=models.BooleanField(default=True)
    """Real paid photo, never sent to unpaid clients, with blurred preview only."""
    owner = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT)
    media = models.OneToOneField("UploadedMedia", on_delete=models.PROTECT, related_name="paid_post_original")
    preview = models.OneToOneField("UploadedMedia", on_delete=models.PROTECT, related_name="paid_post_preview")
    caption = models.CharField(max_length=500,blank=True)
    price_cents = models.PositiveIntegerField()
    active = models.BooleanField(default=True)
    created_at = models.DateTimeField(auto_now_add=True)


class PhotoLike(models.Model):
    """One real authenticated viewer reaction on one photo; no synthetic counters."""
    user = models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.CASCADE)
    post = models.ForeignKey(PaidPost,on_delete=models.CASCADE,related_name='likes')
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        constraints=[models.UniqueConstraint(fields=['user','post'],name='unique_photo_like')]


class ContentUnlock(models.Model):
    """Exactly one settled charge per paid post or reel and buyer."""
    buyer = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT)
    reel = models.ForeignKey(Reel, null=True, blank=True, on_delete=models.PROTECT)
    post = models.ForeignKey(PaidPost, null=True, blank=True, on_delete=models.PROTECT)
    operation = models.OneToOneField("FinancialOperation", on_delete=models.PROTECT)
    created_at = models.DateTimeField(auto_now_add=True)
    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["buyer","reel"],name="one_paid_reel_unlock"),
            models.UniqueConstraint(fields=["buyer","post"],name="one_paid_photo_unlock"),
            models.CheckConstraint(
                condition=(Q(reel__isnull=False,post__isnull=True)|Q(reel__isnull=True,post__isnull=False)),
                name="one_media_content_kind"),
        ]

class ReelLike(models.Model):
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE)
    reel = models.ForeignKey(Reel, on_delete=models.CASCADE, related_name='likes')
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        constraints = [models.UniqueConstraint(
            fields=['user', 'reel'], name='unique_reel_like'
        )]


class Report(models.Model):
    reporter = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT)
    target_type = models.CharField(max_length=32)
    target_id = models.PositiveBigIntegerField()
    reason = models.CharField(max_length=500)
    resolved = models.BooleanField(default=False)
    created_at = models.DateTimeField(auto_now_add=True)

class SessionToken(models.Model):
    admin_verified_at=models.DateTimeField(null=True,blank=True)
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE)
    digest = models.CharField(max_length=64, unique=True)
    expires_at = models.DateTimeField()

class AuthRateLimit(models.Model):
    key = models.CharField(max_length=64, primary_key=True)
    window_start = models.DateTimeField()
    attempts = models.PositiveIntegerField(default=0)


class ServiceReaction(models.Model):
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE)
    service = models.ForeignKey(Service, on_delete=models.CASCADE)
    kind = models.CharField(max_length=10, choices=[('like', 'Like'), ('save', 'Save')])
    class Meta:
        constraints = [models.UniqueConstraint(fields=['user', 'service', 'kind'], name='unique_service_reaction')]

class Follow(models.Model):
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name='follows')
    creator = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name='followers')
    class Meta:
        constraints = [models.UniqueConstraint(fields=['user', 'creator'], name='unique_follow')]

class SupportTicket(models.Model):
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT)
    body = models.CharField(max_length=2000)
    reply = models.CharField(max_length=2000, blank=True)
    created_at = models.DateTimeField(auto_now_add=True)


class BalanceAdjustment(models.Model):
    request_key = models.UUIDField(null=True, blank=True, editable=False)
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT, related_name='balance_adjustments')
    administrator = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT, related_name='issued_balance_adjustments')
    class Meta:
        constraints = [models.UniqueConstraint(fields=['administrator', 'request_key'], name='unique_admin_credit_request')]
    amount_cents = models.PositiveBigIntegerField()
    reason = models.CharField(max_length=300)
    created_at = models.DateTimeField(auto_now_add=True)

class UploadedMedia(models.Model):
    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    owner = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT)
    purpose = models.CharField(max_length=20)
    file = models.FileField(upload_to='uploads/%Y/%m/')
    mime = models.CharField(max_length=40)
    size = models.PositiveIntegerField()
    created_at = models.DateTimeField(auto_now_add=True)

class SellerApplication(models.Model):
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT)
    description = models.CharField(max_length=1000)
    status = models.CharField(max_length=16, default='pending')
    review_note = models.CharField(max_length=300, blank=True)
    reviewer = models.ForeignKey(settings.AUTH_USER_MODEL, null=True, on_delete=models.PROTECT, related_name='seller_reviews')
    created_at = models.DateTimeField(auto_now_add=True)

class TopUp(models.Model):
    quote = models.OneToOneField("TopUpQuote", null=True, blank=True, on_delete=models.PROTECT)
    method = models.CharField(max_length=12, default='usdt')
    late_submission = models.BooleanField(default=False)

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT)
    amount_cents = models.PositiveIntegerField()
    bonus_cents = models.PositiveIntegerField(default=0)
    transaction_hash = models.CharField(max_length=120, unique=True)
    receipt = models.OneToOneField(UploadedMedia, on_delete=models.PROTECT)
    status = models.CharField(max_length=16, default='pending')
    review_note = models.CharField(max_length=300, blank=True)
    reviewer = models.ForeignKey(settings.AUTH_USER_MODEL, null=True, on_delete=models.PROTECT, related_name='topup_reviews')
    created_at = models.DateTimeField(auto_now_add=True)

class PaidWheelConfiguration(models.Model):
    daily_limit=models.PositiveIntegerField(default=20)
    daily_budget_cents=models.PositiveIntegerField(default=50000)
    enabled = models.BooleanField(default=False)
    cost_cents = models.PositiveIntegerField(default=350)
    price_step_cents = models.PositiveIntegerField(default=50)
    maximum_cost_cents = models.PositiveIntegerField(default=1000)
    first_reward_cents = models.PositiveIntegerField(default=500)
    grand_unlock_spend_cents = models.PositiveIntegerField(default=20000)
    prizes = models.JSONField(default=list)
    bankroll_cents = models.PositiveBigIntegerField(default=0)

class PaidSpin(models.Model):
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT)
    request_key = models.UUIDField()
    cost_cents = models.PositiveIntegerField()
    prize_cents = models.PositiveIntegerField()
    prizes_snapshot = models.JSONField()
    created_at = models.DateTimeField(auto_now_add=True)
    class Meta:
        constraints = [models.UniqueConstraint(fields=['user', 'request_key'], name='unique_paid_spin_request')]

class InternalCall(models.Model):
    booking=models.ForeignKey("Booking",null=True,blank=True,on_delete=models.PROTECT)
    ringing_at = models.DateTimeField(null=True, blank=True)
    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    caller = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT, related_name='outgoing_calls')
    callee = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT, related_name='incoming_calls')
    mode = models.CharField(max_length=8, default='audio')
    status = models.CharField(max_length=12, default='ringing')
    created_at = models.DateTimeField(auto_now_add=True)
    accepted_at = models.DateTimeField(null=True)
    ended_at = models.DateTimeField(null=True)
    caller_seen_at = models.DateTimeField(default=timezone.now)
    callee_seen_at = models.DateTimeField(null=True)

class CallSignal(models.Model):
    call = models.ForeignKey(InternalCall, on_delete=models.CASCADE)
    sender = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE)
    kind = models.CharField(max_length=12)
    data = models.JSONField()
    created_at = models.DateTimeField(auto_now_add=True)

class CallTicket(models.Model):
    digest = models.CharField(max_length=64, unique=True)
    call = models.ForeignKey(InternalCall, on_delete=models.CASCADE)
    session = models.ForeignKey(SessionToken, on_delete=models.CASCADE)
    expires_at = models.DateTimeField()
    used_at = models.DateTimeField(null=True)

class PaymentSettings(models.Model):
    shamcash_enabled = models.BooleanField(default=False)
    shamcash_account = models.CharField(max_length=160, blank=True)
    shamcash_currency = models.CharField(max_length=3, default='USD', choices=[('USD','USD'),('SYP','SYP')])
    shamcash_rate = models.DecimalField(max_digits=16, decimal_places=6, default=1)
    shamcash_instructions = models.CharField(max_length=500, blank=True)
    # Independent manual settlement rail. No deposits auto-credit from a receipt.
    syriatel_cash_enabled = models.BooleanField(default=False)
    syriatel_cash_number = models.CharField(max_length=10, default='0997991404')
    # SYP paid per one USD of internal credit; admin must configure before activation.
    syriatel_cash_syp_per_usd = models.DecimalField(max_digits=16, decimal_places=4, default=0)
    syriatel_cash_instructions = models.CharField(max_length=500, blank=True)

class TopUpQuote(models.Model):
    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    user = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT)
    method = models.CharField(max_length=12)
    amount_cents = models.PositiveIntegerField()
    bonus_cents = models.PositiveIntegerField()
    payment_amount = models.DecimalField(max_digits=18, decimal_places=2)
    payment_currency = models.CharField(max_length=4)
    destination = models.CharField(max_length=160)
    expires_at = models.DateTimeField()
    created_at = models.DateTimeField(auto_now_add=True)

class GatewayInvoice(models.Model):
    quote = models.OneToOneField(TopUpQuote,on_delete=models.PROTECT)
    invoice_id = models.CharField(max_length=64,null=True,blank=True,unique=True)
    payment_id = models.CharField(max_length=64,null=True,blank=True,unique=True)
    invoice_url = models.URLField(max_length=500,blank=True)
    status = models.CharField(max_length=32,default='creating')
    credited_at = models.DateTimeField(null=True,blank=True)
    review_required = models.BooleanField(default=False)
    created_at = models.DateTimeField(auto_now_add=True)


class StripeCheckout(models.Model):
    """One Stripe Checkout Session per immutable authenticated top-up quote.

    All wallet credits are granted from verified Stripe events, never returns.
    """
    quote = models.OneToOneField(TopUpQuote, on_delete=models.PROTECT)
    session_id = models.CharField(max_length=255, unique=True, null=True, blank=True)
    session_url = models.URLField(max_length=2048, blank=True)
    payment_intent_id = models.CharField(max_length=255, unique=True, null=True, blank=True)
    status = models.CharField(max_length=32, default='creating')
    credited_at = models.DateTimeField(null=True, blank=True)
    review_required = models.BooleanField(default=False)
    created_at = models.DateTimeField(auto_now_add=True)


class ChatCharge(models.Model):
    message = models.ForeignKey(Message,on_delete=models.PROTECT)
    kind = models.CharField(max_length=12,choices=[('message','Message'),('unlock','Unlock')])
    buyer = models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,related_name='chat_purchases')
    creator = models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,related_name='chat_earnings')
    amount_cents = models.PositiveIntegerField()
    creator_cents = models.PositiveIntegerField()
    platform_cents = models.PositiveIntegerField()
    created_at = models.DateTimeField(auto_now_add=True)
    class Meta:
        constraints=[models.UniqueConstraint(fields=['message','kind','buyer'],name='unique_chat_charge'),models.CheckConstraint(condition=Q(amount_cents=models.F('creator_cents')+models.F('platform_cents')),name='chat_charge_conserved')]

class FinancialOperation(models.Model):
    id=models.UUIDField(primary_key=True,default=uuid.uuid4,editable=False)
    buyer=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,related_name='financial_purchases')
    creator=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,related_name='financial_sales')
    kind=models.CharField(max_length=20)
    request_key=models.UUIDField()
    reference=models.CharField(max_length=64)
    amount_cents=models.PositiveIntegerField()
    creator_cents=models.PositiveIntegerField(default=0)
    platform_cents=models.PositiveIntegerField(default=0)
    status=models.CharField(max_length=16,default='held')
    reason=models.CharField(max_length=300,blank=True)
    created_at=models.DateTimeField(auto_now_add=True)
    settled_at=models.DateTimeField(null=True,blank=True)
    class Meta:
        constraints=[models.UniqueConstraint(fields=['buyer','kind','request_key'],name='unique_financial_operation')]

class LiveBroadcast(models.Model):
    class Meta:
        permissions=[("moderate_livebroadcast","Moderate live broadcasts without financial administration")]
    id=models.UUIDField(primary_key=True,default=uuid.uuid4,editable=False)
    owner=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT)
    title=models.CharField(max_length=120)
    private=models.BooleanField(default=False)
    invite_only=models.BooleanField(default=False)
    invited=models.ManyToManyField(settings.AUTH_USER_MODEL,related_name='live_invitations')
    price_cents=models.PositiveIntegerField(default=0)
    max_viewers=models.PositiveIntegerField(default=25)
    minimum_seconds=models.PositiveIntegerField(default=30)
    status=models.CharField(max_length=20,default='starting')
    started_at=models.DateTimeField(null=True,blank=True)
    ended_at=models.DateTimeField(null=True,blank=True)
    created_at=models.DateTimeField(auto_now_add=True)
    last_checked_at=models.DateTimeField(null=True,blank=True)
    host_missing_at=models.DateTimeField(null=True,blank=True)
    viewers=models.PositiveIntegerField(default=0)
    gifts_enabled=models.BooleanField(default=False)
    end_reason=models.CharField(max_length=200,blank=True)
    cleanup_pending=models.BooleanField(default=False)
    mode=models.CharField(max_length=5,default="video",choices=[("audio","صوت"),("video","فيديو")])
    room_theme=models.CharField(max_length=16,default="royal")
    max_speakers=models.PositiveSmallIntegerField(default=1)
    gift_goal_cents=models.PositiveIntegerField(default=0)
    pinned_comment=models.ForeignKey("LiveComment",on_delete=models.SET_NULL,null=True,blank=True,related_name="pinned_in")
    chat_enabled=models.BooleanField(default=True)
    chat_slow_seconds=models.PositiveSmallIntegerField(default=0)
    block_external_links=models.BooleanField(default=True)
    seat_join_mode=models.CharField(max_length=10,default='request',choices=[('request','طلب'),('free','مفتوح')])
    locked_seat_numbers=models.JSONField(default=list)
    password_hash=models.CharField(max_length=150,blank=True)
    control_revision=models.PositiveIntegerField(default=0)

class LiveAdmission(models.Model):
    session=models.ForeignKey(SessionToken,on_delete=models.SET_NULL,null=True,blank=True)
    broadcast=models.ForeignKey(LiveBroadcast,on_delete=models.PROTECT)
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT)
    operation=models.OneToOneField(FinancialOperation,on_delete=models.PROTECT,null=True,blank=True)
    watched_seconds=models.PositiveIntegerField(default=0)
    connected=models.BooleanField(default=False)
    token_until=models.DateTimeField(null=True,blank=True)
    last_seen_at=models.DateTimeField(null=True,blank=True)
    banned=models.BooleanField(default=False)
    forced_mic_mute=models.BooleanField(default=False)
    password_verified_at=models.DateTimeField(null=True,blank=True)
    created_at=models.DateTimeField(auto_now_add=True)
    class Meta:
        constraints=[models.UniqueConstraint(fields=['broadcast','user'],name='unique_live_admission')]

class LiveComment(models.Model):
    broadcast=models.ForeignKey(LiveBroadcast,on_delete=models.CASCADE)
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.CASCADE)
    text=models.CharField(max_length=300)
    created_at=models.DateTimeField(auto_now_add=True)

class LiveChatRestriction(models.Model):
    broadcast=models.ForeignKey(LiveBroadcast,on_delete=models.CASCADE)
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT)
    muted_until=models.DateTimeField(null=True,blank=True)
    entire_stream=models.BooleanField(default=False)
    reason=models.CharField(max_length=300,blank=True)
    class Meta:
        constraints=[models.UniqueConstraint(fields=['broadcast','user'],name='unique_room_chat_mute')]


class AccountModerationState(models.Model):
    user=models.OneToOneField(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,related_name='moderation_state')
    status=models.CharField(max_length=24,default='active',choices=[
        ('active','Active'),('suspended','Suspended'),('banned_permanent','Permanently banned')])
    suspended_until=models.DateTimeField(null=True,blank=True)
    reason=models.CharField(max_length=500,blank=True)
    updated_by=models.ForeignKey(settings.AUTH_USER_MODEL,null=True,blank=True,
        on_delete=models.PROTECT,related_name='moderation_state_updates')
    version=models.PositiveBigIntegerField(default=0)
    updated_at=models.DateTimeField(auto_now=True)


class LiveHostBan(models.Model):
    host=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,related_name='live_bans_issued')
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,related_name='live_bans_received')
    reason=models.CharField(max_length=300,blank=True)
    created_at=models.DateTimeField(auto_now_add=True)
    class Meta:
        constraints=[models.UniqueConstraint(fields=['host','user'],name='unique_host_lifetime_ban')]


class LiveLike(models.Model):
    broadcast=models.ForeignKey(LiveBroadcast,on_delete=models.CASCADE)
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.CASCADE)
    class Meta:
        constraints=[models.UniqueConstraint(fields=['broadcast','user'],name='unique_live_like')]

class LiveReport(models.Model):
    broadcast=models.ForeignKey(LiveBroadcast,on_delete=models.PROTECT)
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT)
    reason=models.CharField(max_length=500)
    target_user=models.ForeignKey(settings.AUTH_USER_MODEL,null=True,blank=True,on_delete=models.PROTECT,related_name='live_reports_received')
    resolved=models.BooleanField(default=False)
    created_at=models.DateTimeField(auto_now_add=True)

class LiveRoomTicket(models.Model):
    digest=models.CharField(max_length=64,primary_key=True)
    admission=models.ForeignKey(LiveAdmission,on_delete=models.CASCADE)
    session=models.ForeignKey(SessionToken,on_delete=models.CASCADE)
    expires_at=models.DateTimeField()
    used_at=models.DateTimeField(null=True,blank=True)

class UserBlock(models.Model):
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.CASCADE,related_name='blocks_made')
    blocked=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.CASCADE,related_name='blocks_received')
    class Meta:
        constraints=[models.UniqueConstraint(fields=['user','blocked'],name='unique_user_block')]

class AdminAccess(models.Model):
    customized=models.BooleanField(default=False)
    user=models.OneToOneField(settings.AUTH_USER_MODEL,on_delete=models.PROTECT)
    role=models.CharField(max_length=32,default='support')
    permissions=models.JSONField(default=list)
    totp_secret=models.TextField(blank=True)
    totp_enabled=models.BooleanField(default=False)
    last_counter=models.BigIntegerField(default=-1)
    failed_attempts=models.PositiveIntegerField(default=0)
    locked_until=models.DateTimeField(null=True)

class AdminEvent(models.Model):
    details=models.JSONField(default=dict)
    actor=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT)
    action=models.CharField(max_length=80)
    target=models.CharField(max_length=120,blank=True)
    reason=models.CharField(max_length=500)
    result=models.CharField(max_length=32,default='success')
    created_at=models.DateTimeField(auto_now_add=True)
    def save(self,*args,**kwargs):
        if self.pk:raise ValueError('Audit entries are immutable')
        return super().save(*args,**kwargs)
    def delete(self,*args,**kwargs):raise ValueError('Audit entries are immutable')

class AccountSanction(models.Model):
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT)
    actor=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,related_name='sanctions_issued')
    kind=models.CharField(max_length=32)
    reason=models.CharField(max_length=500)
    created_at=models.DateTimeField(auto_now_add=True)
    expires_at=models.DateTimeField(null=True)
    revoked_at=models.DateTimeField(null=True)
    revoked_by=models.ForeignKey(settings.AUTH_USER_MODEL,null=True,on_delete=models.PROTECT,related_name='sanctions_revoked')

class AdminCase(models.Model):
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT)
    kind=models.CharField(max_length=32,default='appeal')
    body=models.CharField(max_length=2000)
    status=models.CharField(max_length=32,default='pending')
    response=models.CharField(max_length=1000,blank=True)
    created_at=models.DateTimeField(auto_now_add=True)

class AdminApproval(models.Model):
    payload=models.JSONField(default=dict)
    id=models.UUIDField(primary_key=True,default=uuid.uuid4,editable=False)
    requester=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,related_name='approval_requests')
    reviewer=models.ForeignKey(settings.AUTH_USER_MODEL,null=True,on_delete=models.PROTECT,related_name='approval_reviews')
    path=models.CharField(max_length=200)
    payload_digest=models.CharField(max_length=64)
    target_user=models.ForeignKey(settings.AUTH_USER_MODEL,null=True,on_delete=models.PROTECT)
    reason=models.CharField(max_length=500)
    status=models.CharField(max_length=20,default='pending')
    expires_at=models.DateTimeField()
    used_at=models.DateTimeField(null=True)
    created_at=models.DateTimeField(auto_now_add=True)

class AdminFeature(models.Model):
    key=models.CharField(max_length=40,primary_key=True)
    enabled=models.BooleanField(default=True)
    reason=models.CharField(max_length=500,blank=True)
    updated_at=models.DateTimeField(auto_now=True)

class AdminNotice(models.Model):
    actor=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT)
    recipient=models.ForeignKey(settings.AUTH_USER_MODEL,null=True,on_delete=models.PROTECT,related_name='admin_notices')
    title=models.CharField(max_length=120)
    body=models.CharField(max_length=1000)
    created_at=models.DateTimeField(auto_now_add=True)

class BenefitGrant(models.Model):
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT)
    actor=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT,related_name='benefits_issued')
    kind=models.CharField(max_length=20)
    value=models.PositiveIntegerField()
    reason=models.CharField(max_length=500)
    expires_at=models.DateTimeField()
    created_at=models.DateTimeField(auto_now_add=True)

class PromotionalGrant(models.Model):
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.PROTECT)
    actor=models.ForeignKey(settings.AUTH_USER_MODEL,null=True,on_delete=models.PROTECT,related_name='promotions_issued')
    reference=models.CharField(max_length=160,unique=True)
    points=models.PositiveIntegerField()
    reason=models.CharField(max_length=500)
    created_at=models.DateTimeField(auto_now_add=True)

class LiveSeat(models.Model):
    admission=models.OneToOneField(LiveAdmission,on_delete=models.CASCADE)
    seat_number=models.PositiveSmallIntegerField(null=True,blank=True)
    mode=models.CharField(max_length=5,choices=[('audio','صوت'),('video','فيديو')])
    status=models.CharField(max_length=10,default='pending')
    updated_at=models.DateTimeField(auto_now=True)

class LiveRoomModerator(models.Model):
    broadcast=models.ForeignKey(LiveBroadcast,on_delete=models.CASCADE)
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.CASCADE)
    class Meta:
        constraints=[models.UniqueConstraint(fields=['broadcast','user'],name='unique_live_room_moderator')]

class LiveGiftDefinition(models.Model):
    code=models.SlugField(primary_key=True,max_length=32)
    name=models.CharField(max_length=60)
    symbol=models.CharField(max_length=8)
    price_cents=models.PositiveIntegerField()
    effect=models.CharField(max_length=10,default='simple',choices=[('simple','عادية'),('animated','متحركة'),('depth','عمق ثلاثي الأبعاد')])
    enabled=models.BooleanField(default=True)

class LivePK(models.Model):
    broadcast=models.ForeignKey(LiveBroadcast,on_delete=models.PROTECT)
    teams=models.JSONField(default=list)
    created_at=models.DateTimeField(auto_now_add=True)
    ends_at=models.DateTimeField()
    cancelled_at=models.DateTimeField(null=True)

class LiveGiftEvent(models.Model):
    broadcast=models.ForeignKey(LiveBroadcast,on_delete=models.PROTECT)
    operation=models.OneToOneField(FinancialOperation,on_delete=models.PROTECT)
    gift_code=models.CharField(max_length=32)
    gift_name=models.CharField(max_length=60)
    symbol=models.CharField(max_length=8)
    effect=models.CharField(max_length=10)
    combo_count=models.PositiveSmallIntegerField(default=1)
    pk_round=models.ForeignKey(LivePK,on_delete=models.PROTECT,null=True)
    team=models.PositiveSmallIntegerField(null=True)
    created_at=models.DateTimeField(auto_now_add=True)

class ExperienceAward(models.Model):
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.CASCADE)
    source=models.CharField(max_length=120)
    points=models.PositiveIntegerField()
    created_at=models.DateTimeField(default=timezone.now)
    class Meta:
        constraints=[models.UniqueConstraint(fields=['user','source'],name='unique_experience_source')]

class PushDevice(models.Model):
    token=models.CharField(max_length=4096,unique=True)
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.CASCADE)
    updated_at=models.DateTimeField(auto_now=True)
    enabled=models.BooleanField(default=True)

class PushDelivery(models.Model):
    device=models.ForeignKey(PushDevice,on_delete=models.CASCADE)
    recipient=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.CASCADE)
    event_key=models.CharField(max_length=150)
    category=models.CharField(max_length=24)
    target=models.CharField(max_length=100)
    title=models.CharField(max_length=100)
    attempts=models.PositiveIntegerField(default=0)
    available_at=models.DateTimeField(default=timezone.now)
    expires_at=models.DateTimeField()
    sent_at=models.DateTimeField(null=True)
    failed=models.BooleanField(default=False)
    class Meta:
        constraints=[models.UniqueConstraint(fields=['device','event_key'],name='unique_push_delivery')]
        indexes=[models.Index(fields=['sent_at','failed','available_at'])]
class UploadSession(models.Model):
    processing = models.CharField(max_length=12,blank=True)
    clip_start = models.PositiveIntegerField(default=0)
    clip_end = models.PositiveIntegerField(default=0)
    request_key=models.UUIDField(null=True,blank=True)
    id=models.UUIDField(primary_key=True,default=uuid.uuid4,editable=False)
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.CASCADE)
    purpose=models.CharField(max_length=24)
    size=models.PositiveIntegerField()
    digest=models.CharField(max_length=64)
    received=models.PositiveIntegerField(default=0)
    created_at=models.DateTimeField(auto_now_add=True)
    media=models.ForeignKey('UploadedMedia',null=True,on_delete=models.SET_NULL)
    class Meta:
        constraints=[models.UniqueConstraint(fields=['user','request_key'],name='unique_upload_request')]

class UploadChunk(models.Model):
    session=models.ForeignKey(UploadSession,on_delete=models.CASCADE)
    offset=models.PositiveIntegerField()
    data=models.BinaryField()
    class Meta:
        constraints=[models.UniqueConstraint(fields=['session','offset'],name='unique_upload_chunk')]
class ReelPreference(models.Model):
    user=models.ForeignKey(settings.AUTH_USER_MODEL,on_delete=models.CASCADE)
    reel=models.ForeignKey(Reel,on_delete=models.CASCADE)
    saved=models.BooleanField(default=False)
    hidden=models.BooleanField(default=False)
    watch_seconds=models.PositiveIntegerField(default=0)
    class Meta:
        constraints=[models.UniqueConstraint(fields=['user','reel'],name='unique_reel_preference')]


class FollowRequest(models.Model):
    requester = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="outgoing_follow_requests")
    recipient = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="incoming_follow_requests")
    created_at = models.DateTimeField(auto_now_add=True)

    class Meta:
        constraints = [
            models.UniqueConstraint(fields=["requester", "recipient"], name="unique_pending_follow"),
            models.CheckConstraint(condition=~Q(requester=models.F("recipient")), name="no_self_pending_follow"),
        ]


class PaymentGatewayConfig(models.Model):
    provider = models.CharField(max_length=24, primary_key=True)
    ciphertext = models.TextField(blank=True, editable=False)
    enabled = models.BooleanField(default=False)
    updated_at = models.DateTimeField(auto_now=True)
    updated_by = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT, null=True, editable=False)


class CoinSaleInventory(models.Model):
    """Non-withdrawable, unissued retail stock, independent of user wallets."""
    key = models.CharField(max_length=32, primary_key=True, default="relaxia-retail", editable=False)
    total_units = models.PositiveBigIntegerField(default=1000000, editable=False)
    reserved_units = models.PositiveBigIntegerField(default=0, editable=False)
    issued_units = models.PositiveBigIntegerField(default=0, editable=False)

    @property
    def available_units(self):
        return self.total_units - self.reserved_units - self.issued_units

    class Meta:
        constraints = [
            models.CheckConstraint(condition=Q(key="relaxia-retail"), name="coin_sale_single_stock"),
            models.CheckConstraint(
                condition=Q(total_units__gte=models.F("reserved_units")+models.F("issued_units")),
                name="coin_sale_stock_not_overallocated",
            ),
        ]

class RetailCoinClaim(models.Model):
    """Private fulfillment ledger for independently verified paid retail orders.

    No customer-facing endpoint can create or modify the payment evidence.
    The provider order and transaction identifiers are unique, as is the
    digest of the one-time code. No raw code or card information is stored.
    """
    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    provider_order = models.CharField(max_length=100, unique=True, editable=False)
    provider_transaction = models.CharField(max_length=100, unique=True, editable=False)
    product_sku = models.CharField(max_length=80, editable=False)
    currency = models.CharField(max_length=3, editable=False)
    amount_minor = models.PositiveBigIntegerField(editable=False)
    units = models.PositiveBigIntegerField(editable=False)
    code_digest = models.CharField(max_length=64, unique=True, editable=False)
    recipient = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.PROTECT, related_name="retail_coin_claims", editable=False)
    provider_verified_at = models.DateTimeField(editable=False)
    expires_at = models.DateTimeField(editable=False)
    held = models.BooleanField(default=True, editable=False)
    redeemed_at = models.DateTimeField(null=True, blank=True, editable=False)

    class Meta:
        constraints = [
            models.CheckConstraint(condition=Q(amount_minor__gt=0) & Q(units__gt=0) & Q(units__lte=1000000), name="retail_claim_positive"),
            models.CheckConstraint(condition=Q(currency="EUR"), name="retail_claim_eur_only"),
        ]

from .gmail_link import RetailGmailLink
