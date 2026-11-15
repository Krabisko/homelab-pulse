# Homelab Pulse

A private Android 17+ app (Material 3 Expressive, Material You colors, Material Symbols icons) that:

- shows whether your servers are up: system `ping`, falling back to a TCP port check
- wakes your desktop PC: LAN broadcast at home, or `etherwake` on Proxmox over SSH when you're away
- suspends the PC over SSH (`sudo systemctl suspend`, locked down with a forced command)
- adds a home-screen widget and a Quick Settings tile

Status is checked only while the app is open, or when you tap refresh on the widget. Nothing runs in the background.

## Build

Requires the Android SDK at `~/Android/Sdk` (platform 37, build-tools 37). JDK 21+ runs Gradle.

```bash
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`./gradlew assembleRelease` builds a minified APK, signed with the debug key, for sideloading.

## Set up

1. Open the app and allow **local network access** (Android 17 asks for it).
2. **Settings:** enter the PC's MAC and IP, and the Proxmox IP.
3. Follow [docs/SETUP.md](docs/SETUP.md) to install the two SSH keys and turn on Wake-on-LAN.
4. Add servers with the **+ Server** button. Tap a card to open its web UI. Long-press or tap the pencil to edit it.
