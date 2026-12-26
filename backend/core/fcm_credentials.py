"""FCM-only credential loading. Never prints secret values, errors, or keys."""
import json
import os
import re
from pathlib import Path

JSON_ENV = 'LAYALI_FCM_CREDENTIALS_JSON'
FCM_SCOPE = 'https://www.googleapis.com/auth/firebase.messaging'
TOKEN_URI = 'https://oauth2.googleapis.com/token'
SENDER_NAME = 'relaxia-fcm-sender'
ANDROID_FCM_PROJECT = 'gen-lang-client-0262570811'  # signed Android client, not website hosting


class FcmCredentialError(ValueError):
    pass


def json_credentials(project, raw):
    """Use a dedicated service account in memory, bound to exact target project.

    A supplied JSON value is authoritative: malformed data never falls back to
    ambient ADC, broad default Firebase Admin, or a different account.
    """
    try:
        if project != ANDROID_FCM_PROJECT:
            raise ValueError()
        if not isinstance(raw, str) or not 100 <= len(raw) <= 65536:
            raise ValueError()
        info = json.loads(raw)
        expected_email = f'{SENDER_NAME}@{project}.iam.gserviceaccount.com'
        if (not isinstance(info, dict) or info.get('type') != 'service_account'
                or info.get('project_id') != project or info.get('client_email') != expected_email
                or info.get('token_uri') != TOKEN_URI
                or info.get('universe_domain', 'googleapis.com') != 'googleapis.com'):
            raise ValueError()
        private_key = info.get('private_key')
        key_id = info.get('private_key_id')
        if (not isinstance(private_key, str) or not 100 <= len(private_key) <= 16384
                or not private_key.startswith('-----BEGIN PRIVATE KEY-----')
                or not isinstance(key_id, str) or not re.fullmatch(r'[A-Za-z0-9_-]{1,128}', key_id)):
            raise ValueError()
        # Whitelist credential fields. In particular, never allow a supplied
        # token endpoint or external/user credentials to redirect the signer.
        from google.oauth2 import service_account
        return service_account.Credentials.from_service_account_info({
            'type': 'service_account', 'project_id': project,
            'client_email': expected_email, 'private_key': private_key,
            'private_key_id': key_id, 'token_uri': TOKEN_URI,
        }, scopes=[FCM_SCOPE])
    except Exception:
        # Do not expose JSON, PEM, library parsing errors or credential metadata.
        raise FcmCredentialError('fcm_credentials_invalid') from None


def credentials_configured():
    project = os.environ.get('FCM_PROJECT_ID', '')
    if not project:
        return False
    if JSON_ENV in os.environ:
        try:
            json_credentials(project, os.environ[JSON_ENV])
        except FcmCredentialError:
            return False
        return True
    # Existing file-based ADC deployments remain compatible.
    path = os.environ.get('GOOGLE_APPLICATION_CREDENTIALS', '')
    try:
        return bool(path and Path(path).is_file() and os.access(path, os.R_OK))
    except (OSError, ValueError):
        return False


def worker_ready():
    from .fcm_pilot import PILOT_SEND,configured_pilot
    return (os.environ.get('FCM_PROJECT_ID')==ANDROID_FCM_PROJECT and
            os.environ.get('LAYALI_PUSH_ENABLED')=='1' and os.environ.get(PILOT_SEND)=='1'
            and configured_pilot() is not None and credentials_configured())
