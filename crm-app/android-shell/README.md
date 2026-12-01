# Careva Plus CRM — Android app (no-SDK build)

A small native Android app (`app.carevaplus.crmplus`, label **Careva Plus CRM**) that runs the
CRM's web build from inside the APK, so it works offline. It is a full-screen WebView:

- The web build ships in `assets/www` and is served on a private https origin
  (`https://appassets.androidplatform.net/`), so browser storage, ES modules and fonts work.
  All CRM data stays on the phone, exactly like the web/PWA version.
- Call, WhatsApp, email and other outside links open in the phone's own apps.
- The back button walks back through the CRM's screens and closes the app on the first one.
- File pickers work (restore a backup, company logo). **Back up now** opens Android's
  "Save to" picker through `window.CarevaAndroid.saveFile` (see `src/lib/backup.ts`).
- The PWA service worker is not used inside the app (everything is already local).

Not included compared with the Capacitor build in `../README.md`: OS task reminders, haptics and
the share sheet. Those need Capacitor's native plugins, which need the Android SDK and Google's
Maven repository.

## Build

```bash
cd crm-app && npm ci
TOOLS=/path/to/tools KEYSTORE=/path/to/careva-crm-debug.p12 ./android-shell/build.sh
# -> android-shell/build/careva-plus-crm.apk
```

`build.sh` lists the four jars `TOOLS` must hold; they all come from Maven Central, and the JDK
does the rest (javac, keytool). Keep the keystore: an APK signed with another key won't install
over this one. Bump `VERSION_CODE` / `VERSION_NAME` for each new release.

## Install on a phone

Copy the APK to the phone, open it, and allow "Install unknown apps" for your file manager or
browser when Android asks. Android 7.0 or newer.
