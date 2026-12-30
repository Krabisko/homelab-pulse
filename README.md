# Homelab Pulse

![Homelab Pulse on Android](docs/showcase.webp)

[Watch the full video](../../releases/latest)

An Android 12+ app (Material 3 Expressive, Material You colors, Material Symbols icons) for watching and controlling a homelab:

- shows whether your machines are up: system `ping`, falling back to a TCP port check, as tiles or a host tree
- shows CPU, RAM, temperature and network for Linux machines set up with the PC or relay script, in tiles and donuts you can reorder and hide
- wakes PCs by LAN broadcast at home, or through a relay (Proxmox) over SSH when you're away, and suspends, locks or logs them out over SSH (forced commands)
- reads one status line from services: Proxmox (guests, with start/stop buttons), OPNsense, TrueNAS, Pi-hole (with pause), Jellyfin, Plex, Home Assistant, Sonarr, Radarr, UPS (NUT)
- runs your own one-tap actions on a machine (root, from a folder only root can write to)
- alerts when a machine stays down, and keeps 30 days of uptime and incidents
- scans the LAN for machines to add, opens an SSH session in Termux, backs up and restores your setup
- supports several homelabs on separate networks (off by default, Settings → Advanced)
- adds a home-screen widget, Quick Settings tiles, an app lock and optional haptics

No account and no cloud: everything stays on the phone. Keys and tokens are encrypted with the Android Keystore and are not in backups.

Status is checked every 30 seconds while the app is open, when you tap refresh on the widget, and about every 15 minutes in the background (for the widget and for "machine down" alerts on machines where you turned them on).

## Versions

The latest release is 1.1.1 (tag `v1.1.1`); `master` has newer, unreleased changes (1.2.0). The `1.0` branch is the earlier 1.0.0-beta line.

## Build

Requires the Android SDK at `~/Android/Sdk` (platform 37, build-tools 37). JDK 21+ runs Gradle.

```bash
git clone https://github.com/Krabisko/homelab-pulse.git
cd homelab-pulse
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`./gradlew assembleRelease` builds a minified APK, signed with the debug key, for sideloading. Each computer has its own debug key, so an APK built elsewhere cannot update yours: Android makes you uninstall first, which erases the app's data, and backups do not contain keys or tokens. `./gradlew bundleRelease` makes the Play bundle, see [docs/PLAY_STORE.md](docs/PLAY_STORE.md).

## Set up

Open the app and tap **?** (Setup and help). It gives you one script to paste on each PC and one for the wake relay, and walks through the rest. The same guide, with what each script does, is in [docs/SETUP.md](docs/SETUP.md).

## Legal

MIT licensed ([LICENSE](LICENSE)). [Privacy Policy](docs/legal/PRIVACY.md), [Terms of Service](docs/legal/TERMS.md), [open-source notices](docs/legal/NOTICES.md): also in the app under **? → Legal**. The setup scripts change your machines: read them first. Not affiliated with Proxmox, TrueNAS, OPNsense, Pi-hole, Jellyfin, Plex, Home Assistant, Sonarr, Radarr, Termux or WireGuard.

Bugs and ideas: [GitHub Issues](../../issues). Private contact: krabiskogit@gmail.com
