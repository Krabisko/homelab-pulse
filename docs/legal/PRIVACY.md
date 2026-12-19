Privacy Policy
Homelab Pulse 1.2.0. Last updated: 19 December 2026.

Short version: Homelab Pulse does not collect, send or share any personal data with the developer or anyone else. Everything stays on your phone and talks only to the machines you add.

Who is responsible
Michal Hečko, Slovakia. Contact: krabiskogit@gmail.com.

What the app stores on your phone
- The machines you add: names, types, IP addresses or host names, MAC addresses, SSH user names, and the order you arrange them in.
- Your settings: dashboard layout, title, wake relay address, and similar choices.
- Five SSH private keys (wake, suspend, stats, actions, lock and log out), made on your phone. They are encrypted with a key in the Android Keystore and kept in the app's private storage.
- The API tokens and passwords you enter for services (Pi-hole, Jellyfin, Plex, Home Assistant, Sonarr, Radarr, Proxmox, OPNsense, TrueNAS). They are encrypted the same way and sent only to the address you entered for that service.
- For https services with a self-signed certificate, a fingerprint of the first certificate seen, so the app can refuse a different one later.
- A history of up or down results per machine, kept for 30 days, and the setting for "silence alerts".
- The SSH host keys of your machines, pinned the first time you connect, so the app can notice if a machine's identity changes.
This data never leaves the phone through the app. Android backup is switched off for the app, so it is not copied to Google Drive or to a new phone. Uninstalling the app deletes all of it, including the keys.

What the app sends over the network
Only to the addresses you enter, and only for what you ask the app to do:
- Ping and TCP port checks, to show whether a machine is up. Done every 30 seconds while the app is open, and when you tap refresh on the widget.
- Wake-on-LAN packets, on your local network, or through your own relay machine over SSH.
- SSH connections to your machines, to suspend, lock or log them out, to read CPU, RAM, temperature and network figures, and to run the one-tap actions you set up on a machine.
- Requests to the services you add (their web or API address), to read a status line, to start or stop a Proxmox guest, or to pause Pi-hole blocking when you ask.
- "Scan network" (only when you tap it) tries a few ports on the addresses of your own local subnet and, if you added an OPNsense token, asks your router for its list of known devices.
The developer runs no server, receives none of this traffic and cannot see it.

What the app does not do
- No accounts, no sign-in.
- No analytics, no crash reporting, no advertising, no tracking.
- No third-party SDKs that collect data.
- No location, contacts, camera, microphone, photos or files are read.
- Nothing is sent to anyone but your own machines. About every 15 minutes Android lets the app run a check in the background, to refresh the widget and to send a "machine down" notification for machines you turned alerts on for. It makes the same connections as above and nothing more.

Permissions
- Internet, network state and Wi-Fi state: to reach your machines and find your network's broadcast address.
- Local network access (asked on Android 17 and later): to talk to devices on your home network.
- Notifications: only for the "machine down" alerts you turn on.
- Fingerprint or screen lock: only if you turn on the app lock; Android does the check and the app never sees your fingerprint.
- Run commands in Termux: only used by "Open terminal", to start an SSH session in Termux.

Feedback e-mail
Tapping "Send feedback" opens your own e-mail app with a draft to the address above. Nothing is sent unless you send it. If you write to me, I see your e-mail address and message, and I use them only to answer you. I delete the conversation when it is no longer needed.

Children
The app is not aimed at children and collects no data about anyone.

Your rights
I hold no personal data about you from the app, so there is nothing to access, correct or delete on my side. If you e-mailed me and want that deleted, write to the address above. Under the GDPR you may also complain to the Slovak supervisory authority, Úrad na ochranu osobných údajov Slovenskej republiky (dataprotection.gov.sk).

Changes
If the app ever starts handling data differently, this policy changes first and the app's version notes say so. The current text is always in the app (Setup and help, then Legal) and in the repository under docs/legal.
