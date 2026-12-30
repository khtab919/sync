from core import push, accounts, uploads, discovery
from core import admin_control,admin_discipline,firestore_realtime
from core import platform_features
from core import live
from django.contrib import admin
from django.urls import path
from core import views, mobile_admin, commerce, calling, nowpayments, stripe_checkout, paid_content, wallet_v2
from core import publication
urlpatterns = [path('api/publications/<str:kind>/<int:item_id>/comments',publication.comments),path('api/public-identities',views.public_identities),path('api/firebase/custom-token',firestore_realtime.custom_token),path('api/admin/control/discipline',admin_discipline.discipline),path('api/account/status',admin_discipline.check_account_status),path('s/<str:kind>/<str:target>',discovery.share),path('api/creator/insights',discovery.insights),path('api/reels/<int:reel_id>/action',discovery.reel_action),path('api/account/reset/request',accounts.reset_request),path('api/account/reset/confirm',accounts.reset_confirm),path('api/account/security',accounts.security),path('api/uploads',uploads.start),path('api/uploads/<uuid:upload_id>/chunk',uploads.chunk),path('api/uploads/<uuid:upload_id>/finish',uploads.finish),path('api/push/devices',push.devices),path('api/admin/live/gifts',live.gift_administration),path('api/accounts/search',views.search_accounts),path('api/admin/control/communications',admin_control.communications),path('api/admin/control/wheel-limits',admin_control.wheel_limits),path('api/admin/control/benefits',admin_control.benefits),path('api/admin/auth',admin_control.authentication),path('api/admin/control/dashboard',admin_control.dashboard),path('api/admin/control/roles',admin_control.roles),path('api/admin/control/preview/<int:user_id>',admin_control.preview),path('api/admin/control/sanctions',admin_control.sanctions),path('api/admin/control/cases',admin_control.cases),path('api/my-cases',admin_control.my_cases),path('api/admin/control/audit',admin_control.audit_log),path('api/admin/control/approvals',admin_control.approvals),path('api/admin/control/settings',admin_control.settings_control),path('api/admin/control/notices',admin_control.notices),path('api/notices',admin_control.inbox),path('api/notifications',wallet_v2.notifications),path('api/nowpayments/payout-ipn',wallet_v2.payout_ipn),path('api/admin/bookings',platform_features.admin_bookings),path('api/admin/payouts',wallet_v2.payouts),path('api/blocks',platform_features.blocks),path('api/messages/<int:message_id>/action',platform_features.message_action),path('api/bookings/<uuid:booking_id>',platform_features.booking_action),path('api/financial-history',platform_features.financial_history),path('api/receipts/<str:reference>',platform_features.receipt),path('api/live',live.broadcasts),path('api/live/authorize',live.authorize),path('api/live/<uuid:broadcast_id>',live.detail),path('api/live/<uuid:broadcast_id>/admission',live.admission),path('api/live/<uuid:broadcast_id>/room',live.room),path('api/live/<uuid:broadcast_id>/control',live.control),path('api/live/<uuid:broadcast_id>/events',live.events),path('api/admin/live',live.administration),path('api/messages/<int:message_id>/unlock',commerce.unlock_message),path('api/presence',views.presence),path('api/messages/<int:peer_id>/read',views.read_messages),path('api/delivery/incoming',views.incoming_messages),path('api/delivery/acknowledge',views.acknowledge_messages),path('api/stripe/checkout',stripe_checkout.create_checkout),path('api/stripe/status/<uuid:quote_id>',stripe_checkout.status),path('api/stripe/webhook',stripe_checkout.webhook),path('api/stripe/return',stripe_checkout.return_page),path('api/nowpayments/invoices',nowpayments.create_invoice),path('api/nowpayments/direct',nowpayments.direct_payment),path('api/nowpayments/status/<uuid:quote_id>',nowpayments.status),path('api/nowpayments/ipn',nowpayments.ipn),path('api/nowpayments/return',nowpayments.return_page),path('api/messages/<int:peer_id>/delivered', views.delivered), path('api/topup-quotes', commerce.quotes), path('api/admin/payment-settings', commerce.payment_settings), path('api/calls', calling.calls), path('api/calls/<uuid:call_id>', calling.call_detail), path('api/calls/<uuid:call_id>/ticket', calling.ticket), path('api/calls/<uuid:call_id>/room', calling.room), path('api/calls/<uuid:call_id>/signal', calling.signal), path('api/admin/wheel', commerce.wheel_configuration), path('api/upload', commerce.upload), path('api/media/<uuid:media_id>', commerce.media_file), path('api/payment-info', commerce.payment_info), path('api/payment-qr', commerce.payment_qr), path('api/topups', commerce.topups), path('api/seller-requests', commerce.seller_requests), path('api/promotion/wheel', commerce.paid_wheel), path('api/admin/requests', commerce.review_requests), path('api/admin/accounts', mobile_admin.accounts), path('api/admin/accounts/<int:user_id>', mobile_admin.account), path('api/admin/moderation', mobile_admin.moderation), path('api/creators', views.creators), path('api/creators/<int:creator_id>', views.creator_detail), path('api/creators/<int:creator_id>/follow', views.follow), path('api/services/<int:service_id>/reaction', views.reaction), path('api/saved', views.saved), path('api/conversations', views.conversations), path('api/support', views.support),  path('health/', views.health), path('api/register', views.register), path('api/login', views.login), path('api/logout', views.logout), path('api/me', views.me), path('api/services', views.services), path('api/bookings', views.bookings), path('api/messages/<int:peer_id>', views.messages), path('api/reels', views.reels), path('api/creators/<int:creator_id>/content',paid_content.creator_content),
path('api/paid-posts',paid_content.paid_posts),
path('api/paid-posts/<int:post_id>',paid_content.paid_post_detail),
path('api/paid-posts/<int:post_id>/like',paid_content.photo_like),
path('api/content/<str:kind>/<int:item_id>/unlock',paid_content.unlock),
path('api/reels/<int:reel_id>',views.reel_detail),
path('api/services/<int:service_id>',views.service_detail),
path('api/reels/<int:reel_id>/like', views.reel_like), path('api/wallet', views.wallet), path('api/withdrawals', wallet_v2.withdrawals), path('api/reports', views.reports)]

# First-party browser portal; feature readiness remains disabled by default.
from core import web_portal, web_full
urlpatterns += [path("web/",web_portal.portal,name="relaxia-web"),
    path("web/asset/<str:kind>/<int:item_id>/<str:variant>/",web_portal.media,name="relaxia-web-media"),
    path("web/api/<path:action>/",web_full.api,name="relaxia-web-api"),
    path("web/session-room/",web_full.room,name="relaxia-web-room")]

urlpatterns += [path("api/messages/<int:peer_id>/request", views.message_request_decision), path("api/message-requests/count",views.message_request_count)]


from core import app_release, follow_requests, gateway_vault
urlpatterns += [
    path("api/app-version", app_release.version),
    path("api/admin/control/payment-gateways", gateway_vault.settings),
    path("api/people/<int:account_id>", follow_requests.people),
    path("api/follow-requests/<int:requester_id>", follow_requests.decide),
]


from core import retail_redeem
urlpatterns += [path("api/retail/redeem", retail_redeem.redeem),
                path("api/retail/receipts", retail_redeem.receipts)]

from core import shopify_paid
urlpatterns += [path("api/shopify/orders-paid", shopify_paid.paid)]

from core import gmail_link
urlpatterns = [path("oauth/google/start", gmail_link.start),
               path("oauth/google/callback", gmail_link.callback)] + urlpatterns

from core import retail_shop_link
urlpatterns = [path("retail/shopify/setup",retail_shop_link.setup)] + urlpatterns
