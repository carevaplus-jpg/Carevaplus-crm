# JARVIS updates

JARVIS reads `jarvis/update.json` here every few hours. When it names a newer version, the app downloads that APK, checks its SHA-256 and installs it with Android's installer (Android also checks the signature matches). This branch holds only the newest version.
