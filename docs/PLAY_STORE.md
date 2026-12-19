# Google Play checklist

Not submitted yet: waiting for Play developer verification. Everything the console asks for is here.

## Before upload
- Upload key: `keytool -genkeypair -v -keystore ~/pulse-upload.jks -alias pulse -keyalg RSA -keysize 4096 -validity 10000`. Keep the file and passwords out of the repo.
- Build: `PULSE_KEYSTORE=~/pulse-upload.jks PULSE_KEYSTORE_PASSWORD=… PULSE_KEY_ALIAS=pulse PULSE_KEY_PASSWORD=… ./gradlew bundleRelease`. Output: `app/build/outputs/bundle/release/app-release.aab`.
- A build with this key cannot update over an APK signed with the debug key: uninstall first, or sideload with the old build.
- New personal accounts must run a closed test with 12 testers for 14 days before production. minSdk 31: testers need Android 12 or later.

## Store listing
- App name: Homelab Pulse
- Short description (80): See if your home servers are up, and wake or suspend your PCs.
- Full description: Homelab Pulse shows whether your computers, servers, VMs and network gear are online, with CPU, RAM, temperature and network for Linux machines. Wake PCs with Wake-on-LAN at home, or through a relay over your VPN. Suspend, lock or log out PCs over SSH. Home-screen widget and Quick Settings tile. No account, no ads, no tracking: everything stays on your phone. Needs Android 12.
- Category: Tools. Contact e-mail: krabiskogit@gmail.com
- Privacy policy URL: `https://github.com/Krabisko/homelab-pulse/blob/master/docs/legal/PRIVACY.md`
- Screenshots: phone, at least 2, from the release build.

## App content answers
- Ads: no. Account needed: no. Target audience: 18+, not for children. Content rating: no violence, no user content, no purchases.
- Data safety: data collected: none. Data shared: none. Encrypted in transit: not applicable (nothing sent to the developer). Deletion: uninstall.
- Permissions: INTERNET, ACCESS_NETWORK_STATE, ACCESS_WIFI_STATE, ACCESS_LOCAL_NETWORK, POST_NOTIFICATIONS (machine-down alerts), USE_BIOMETRIC (app lock) and `com.termux.permission.RUN_COMMAND` (Open terminal; works only if the user also allows it in Termux). None needs a declaration form.
- No sensitive-permission, background-location or foreground-service declarations: the app uses none.
- Government app / financial / health: no.
