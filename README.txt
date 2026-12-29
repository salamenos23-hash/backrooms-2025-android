BACKROOMS 2025 - Android app project

Build the APK (free, about 10 minutes):
1. Install Android Studio (developer.android.com/studio).
2. File > Open > pick this folder (Backrooms2025). Let it sync (it downloads what it needs).
3. Build > Build APK(s). Android Studio shows "locate" when done; app-debug.apk is in app/build/outputs/apk/debug/.
4. Copy the APK to your phone, tap it, allow "install unknown apps" when asked.

The game needs internet to start (it loads three.js and PeerJS online) and for online rooms.
To update the game later, replace app/src/main/assets/index.html with the new "Backrooms XR.html" and rebuild.

NEBULA FILES - purple/futuristic file manager (new module: filemanager/)
A full file browser: internal storage, folders, create/rename/delete/copy/move,
multi-select, search, sort, grid/list toggle, quick category filters (Images,
Videos, Audio, Documents, Downloads, APKs), storage usage gauge, and sharing
files to other apps. Builds as its own APK (NebulaFiles.apk) alongside the
other modules. The GitHub Actions workflow (.github/workflows/build.yml)
builds it automatically on every push and attaches it to the "latest" release.
