# Homelab Pulse

A private Android 17+ app (Material 3 Expressive, Material You colors, Material Symbols icons) that:

- shows whether your machines are up: system `ping`, falling back to a TCP port check
- groups them as computers, servers, VMs and network gear, as tiles or as a host tree (Settings)
- shows CPU, RAM, temperature and network for Linux machines set up with the PC or relay script
- wakes any number of PCs: LAN broadcast at home, or a relay (Proxmox) over SSH when you're away
- suspends PCs over SSH (`sudo systemctl suspend`, locked down with a forced command)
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

Open the app and tap **?** (Setup and help). It gives you one script to paste on each PC and one for the wake relay, and walks through the rest. The same guide, with what each script does, is in [docs/SETUP.md](docs/SETUP.md).

Feedback: krabiskogit@gmail.com
