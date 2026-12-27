"""Reversible public maintenance gate; never modifies account or financial data."""
import os
import json
from django.http import HttpResponse, JsonResponse

MESSAGE = "تم إيقاف التطبيق مؤقتًا"
REASON = "سيعود Relaxia للعمل عند انتهاء الإيقاف المؤقت. حسابك ورصيدك محفوظان."
CALLBACKS = frozenset(("/api/stripe/webhook", "/api/nowpayments/ipn", "/api/nowpayments/payout-ipn"))
READ_ONLY = frozenset(("/api/me", "/api/notifications", "/api/notices"))

def enabled():
    return os.environ.get("RELAXIA_MAINTENANCE_MODE", "0") == "1"

class MaintenanceMiddleware:
    def __init__(self, get_response):
        self.get_response = get_response

    def __call__(self, request):
        if not enabled():
            return self.get_response(request)
        path, method = request.path_info, request.method
        # Provider callbacks retain their existing signature verification so
        # in-flight settlements and refunds can be reconciled during downtime.
        if path == "/health/" and method in ("GET", "HEAD"):
            response = self.get_response(request)
            if method == "GET" and response.status_code == 200 and response.get("Content-Type", "").startswith("application/json"):
                state = json.loads(response.content)
                state.update(maintenance=True, maintenance_message=MESSAGE)
                response = JsonResponse(state)
                response["Cache-Control"] = "no-store"
            return response
        if (path in CALLBACKS and method == "POST"
                or path.startswith("/api/admin/")
                or path in READ_ONLY and method in ("GET", "HEAD")
                or path == "/api/notifications" and method == "POST"):
            return self.get_response(request)
        if path.startswith("/api/"):
            response = JsonResponse({"error": "app_maintenance", "message": MESSAGE,
                                     "maintenance": True, "detail": REASON}, status=503)
        else:
            response = HttpResponse(
                '<!doctype html><html lang="ar" dir="rtl"><meta charset="utf-8">'
                '<meta name="viewport" content="width=device-width,initial-scale=1">'
                '<title>Relaxia</title><main><h1>'+MESSAGE+'</h1><p>'+REASON+'</p></main></html>',
                status=503, content_type="text/html; charset=utf-8")
        response["Retry-After"] = "300"
        response["Cache-Control"] = "no-store"
        return response
