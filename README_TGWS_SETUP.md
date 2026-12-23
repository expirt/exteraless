# exteraless + TG WS Proxy (Ready-to-Push)

All files are already patched and in their exact repository paths.

## 1. Extract
Unzip `exteraless-tgws-ready.zip` directly into the root of your forked `exteraless` repo and overwrite `AndroidManifest.xml` and `ProxyListActivity.java` when prompted.

## 2. Included Files
- `TMessagesProj/src/main/AndroidManifest.xml` (patched with `TgWsProxyService`)
- `TMessagesProj/src/main/java/org/telegram/ui/ProxyListActivity.java` (patched with **TG WS Proxy** toggle & settings rows)
- `TMessagesProj/src/main/java/org/telegram/messenger/proxy/TgWsProxyConfig.kt`
- `TMessagesProj/src/main/java/org/telegram/messenger/proxy/TgWsProxyService.kt`
- `TMessagesProj/src/main/java/org/telegram/messenger/proxy/TgWsProxyHelper.java`
- `.github/workflows/build-apk.yml`

## 3. GitHub Actions Secrets
In your GitHub repo (`Settings -> Secrets and variables -> Actions`), add:
- `LOCAL_PROPERTIES`: base64-encoded `local.properties` containing `TELEGRAM_APP_ID`, `TELEGRAM_APP_HASH`, and optional signing keys (`KEYSTORE_PASS`, `ALIAS_NAME`, `ALIAS_PASS`).
- `RELEASE_KEYSTORE`: base64-encoded `TMessagesProj/release.keystore` (optional).

## 4. Push & Build
Commit and push to `main` (or trigger **Build APK** manually from the **Actions** tab).
