# TG WS Proxy — Final Overlay Package for exteraless

## Contents
- `TMessagesProj/src/main/java/org/telegram/messenger/proxy/TgWsProxyConfig.kt` — Persistent config (port, secret, WS domain, CF Worker domain).
- `TMessagesProj/src/main/java/org/telegram/messenger/proxy/TgWsProxyService.kt` — Local TCP listener (`127.0.0.1:1443`) + OkHttp binary WebSocket relay + `SharedConfig`/`ConnectionsManager` auto-registration.
- `TMessagesProj/src/main/java/org/telegram/messenger/proxy/TgWsProxyHelper.java` — Toggle cell helper + native Telegram `AlertDialog` settings modal (port, WS domain, CF Worker domain, regenerate secret).
- `patches/integrate_tgws.py` — Auto-registers `TgWsProxyService` in `TMessagesProj/src/main/AndroidManifest.xml`.
- `.github/workflows/build-apk.yml` — GitHub Actions CI workflow (`JDK 21`, `Python 3.11`, `nasm`, `arm64-v8a` APK).

## Setup (4 steps)
1. **Extract** this ZIP into the root of your cloned `exteraless` fork.
2. **Patch the manifest:**
   ```bash
   python3 patches/integrate_tgws.py
   ```
3. **Add GitHub Actions Secrets** (`Settings -> Secrets and variables -> Actions`):
   - `LOCAL_PROPERTIES`: base64-encoded `local.properties` (`TELEGRAM_APP_ID`, `TELEGRAM_APP_HASH`, and optional signing keys `KEYSTORE_PASS`, `ALIAS_NAME`, `ALIAS_PASS`).
   - `RELEASE_KEYSTORE`: base64-encoded `TMessagesProj/release.keystore` (optional).
4. **Hook into `ProxyListActivity.java`** (using `TgWsProxyHelper.bindToggleCell`, `TgWsProxyHelper.onToggleClicked`, `TgWsProxyHelper.bindConfigCell`, and `TgWsProxyHelper.showConfigDialog`), then commit and push to `main`.
