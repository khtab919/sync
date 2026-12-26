"""Public presentation only. Never change account identifiers or authentication."""
import re

_GENERATED = re.compile(r'@?member_[0-9a-f]{16}', re.IGNORECASE)

def public_label(display_name, public_id=''):
    name = str(display_name or '').strip()
    if name and not _GENERATED.search(name) and not name.startswith('@'):
        return name
    identifier = str(public_id or '')
    return 'ID: ' + identifier if re.fullmatch(r'[1-9][0-9]{4}', identifier) else 'مستخدم Relaxia'

def public_name(user):
    profile = getattr(user, 'profile', None)
    return public_label(getattr(profile, 'display_name', ''), getattr(profile, 'public_id', ''))
