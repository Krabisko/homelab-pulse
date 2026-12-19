Terms of Service
Homelab Pulse 1.2.0. Last updated: 19 December 2026.

By installing or using Homelab Pulse you agree to these terms. If you don't agree, don't use the app.

1. What the app is
Homelab Pulse is a free tool to see whether your own computers and servers are up, to wake, suspend, lock and log them out, and to read basic stats. It is offered by Michal Hečko ("I"), Slovakia, contact krabiskogit@gmail.com. The source code is open under the MIT license (file LICENSE).

2. Beta
Version 1.0 is a beta. Expect bugs and changes. Features may change or be removed, and I may stop maintaining the app at any time.

3. Use only on machines you may control
Use the app only with machines and networks that you own or are allowed to administer. You are responsible for what you do with it.

4. Setup scripts change your machines
The app generates shell scripts that you paste into your machines. They create a system user, add a sudo rule, install small helper programs, edit SSH authorized keys, and may turn on SSH and Wake-on-LAN. Read each script before you run it. You run it at your own risk. The app can then suspend, lock, log out and wake those machines. Logging out closes the desktop session and loses unsaved work. Save your work first: suspending a machine can lose unsaved data and interrupt running jobs.

5. Your keys
SSH keys are made on your phone and cannot be recovered. If you lose the phone or uninstall the app, make new keys and run the scripts again. If your phone is lost or stolen, use "Make new keys" or remove the keys from your machines' authorized_keys files.

6. No warranty
The app is provided "as is", without warranty of any kind, to the extent the law allows. I don't promise that it is free of errors, that a machine will wake or suspend, or that the displayed status and stats are correct or current.

7. Limit of liability
To the extent the law allows, I am not liable for any loss or damage arising from use of the app, including lost data, downtime, damaged hardware, security incidents on your network or lost profit. Nothing here limits liability that cannot be limited by law, for example for intentional harm, or your mandatory consumer rights.

8. Other products
Proxmox, TrueNAS, OPNsense, WireGuard, Linux, Android, Google Play and other names are trademarks of their owners. Homelab Pulse is independent and is not affiliated with, endorsed by or sponsored by any of them. Names appear only to say which software the app can work with.

9. Open source and third-party software
The app's code is MIT licensed. It includes open-source libraries under their own licenses, listed in NOTICES in the app and in the repository.

10. Changes to these terms
I may update these terms. The version shipped with the app applies to that version. Continued use after an update means you accept it.

11. Governing law
These terms are governed by the law of the Slovak Republic. If you are a consumer in the EU, you keep the mandatory consumer protection of the country where you live. Disputes go to the competent courts of the Slovak Republic, unless mandatory law gives you another forum.

12. Contact
krabiskogit@gmail.com
