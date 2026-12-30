"""Transactional mail for retail claims only. No Gmail inbox access."""
import base64
import json
import os
from email.message import EmailMessage
from urllib.parse import urlencode
from urllib.request import Request, urlopen


def ready():
    return all(os.environ.get("RELAXIA_GMAIL_"+k) for k in
               ("FROM", "CLIENT_ID", "CLIENT_SECRET", "REFRESH_TOKEN"))


def post(request):
    with urlopen(request, timeout=8) as response:
        return json.load(response)


def deliver(subject, body, recipient):
    if not ready():
        raise RuntimeError("Gmail credentials missing")
    msg = EmailMessage()
    msg["From"] = os.environ["RELAXIA_GMAIL_FROM"]
    msg["To"] = recipient
    if len(msg["To"].addresses) != 1 or msg["To"].addresses[0].addr_spec != recipient:
        raise ValueError("Single recipient required")
    msg["Subject"] = subject
    msg.set_content(body)
    form = urlencode(dict(client_id=os.environ["RELAXIA_GMAIL_CLIENT_ID"],
                          client_secret=os.environ["RELAXIA_GMAIL_CLIENT_SECRET"],
                          refresh_token=os.environ["RELAXIA_GMAIL_REFRESH_TOKEN"],
                          grant_type="refresh_token")).encode()
    token = post(Request("https://oauth2.googleapis.com/token", data=form))["access_token"]
    if not token:
        raise RuntimeError("No Gmail authorization")
    raw = base64.urlsafe_b64encode(msg.as_bytes()).decode("ascii")
    result = post(Request("https://gmail.googleapis.com/gmail/v1/users/me/messages/send",
                          data=json.dumps({"raw":raw}).encode(),
                          headers={"Authorization":"Bearer "+token,"Content-Type":"application/json"}))
    return int(bool(result.get("id")))
