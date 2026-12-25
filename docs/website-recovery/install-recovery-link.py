#!/usr/bin/env python3
"""Install review-only, disabled-by-default link on the separate Firebase site."""
import argparse
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("public", type=Path, help="Actual current Firebase public directory")
parser.add_argument("--enable", action="store_true", help="Use only after verifying backend route and mail delivery")
args = parser.parse_args()
index = args.public / "index.html"
source = index.read_text(encoding="utf-8")
marker = 'data-relaxia-recovery'
anchor = '<a class="how-link" href="#installation">'
if source.count(marker) > 1:
    raise SystemExit("Unexpected duplicate recovery link; inspect site manually.")
if marker not in source:
    if source.count(anchor) != 1:
        raise SystemExit("Unknown template. No changes made; locate account recovery anchor manually.")
    pos = source.index("</a>", source.index(anchor)) + len("</a>")
    source = source[:pos] + '''
<a data-relaxia-recovery class="how-link" hidden href="https://relaxia-mobile-production.up.railway.app/account/recover/">نسيت كلمة المرور؟ استعادة حساب Relaxia <span aria-hidden="true">←</span></a>
''' + source[pos:]
old = '<a data-relaxia-recovery class="how-link" hidden href='
new = '<a data-relaxia-recovery class="how-link" href='
if args.enable:
    source = source.replace(old, new, 1)
else:
    source = source.replace(new, old, 1)
index.write_text(source, encoding="utf-8")
print("Account recovery link installed (enabled only after --enable). APK and download-config.js unchanged.")
