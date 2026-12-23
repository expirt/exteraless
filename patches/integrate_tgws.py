#!/usr/bin/env python3
"""Idempotent patcher to register TgWsProxyService in exteraless's AndroidManifest.xml."""
from pathlib import Path
import sys

manifest_path = Path("TMessagesProj/src/main/AndroidManifest.xml")
service_entry = '''        <service
            android:name="org.telegram.messenger.proxy.TgWsProxyService"
            android:exported="false" />'''

if not manifest_path.exists():
    print(f"ERROR: {manifest_path} not found. Run this script from the root of your exteraless fork.")
    sys.exit(1)

text = manifest_path.read_text(encoding="utf-8")
if "org.telegram.messenger.proxy.TgWsProxyService" in text:
    print("OK: TgWsProxyService is already registered in AndroidManifest.xml.")
else:
    if "</application>" not in text:
        print("ERROR: Could not find </application> tag in AndroidManifest.xml.")
        sys.exit(1)
    updated = text.replace("</application>", f"{service_entry}\n    </application>", 1)
    manifest_path.write_text(updated, encoding="utf-8")
    print("PATCHED: Added TgWsProxyService to TMessagesProj/src/main/AndroidManifest.xml")

print()
print("Next step: In ProxyListActivity.java, bind TgWsProxyHelper.bindToggleCell(...) and")
print("TgWsProxyHelper.showConfigDialog(...) to your two rows inside the Proxy Settings list.")
