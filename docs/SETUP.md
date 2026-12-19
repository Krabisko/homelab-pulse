# Setup

The app walks you through setup: **dashboard → ? (Setup and help)**. This page is the same guide, plus what the scripts do.

Pulse never stores a password. It makes five Ed25519 keys on the phone (wake, suspend, stats, actions, session). On each machine every key is locked to **one forced command**, so a stolen phone key can only wake PCs, suspend, lock or log out a PC, read its stats, or run an action you wrote on that machine.

## 1. Each PC: PC setup script

In the app, open **Setup and help → Set up each PC**, then **Copy** or **Share** the script. Paste the whole thing into a bash terminal on the PC. It asks for your password once (`sudo`) and is safe to run again.

It needs systemd, sudo and the OpenSSH server. It:

- creates the locked system user `pulsesleep`
- writes `/etc/sudoers.d/50-pulsesleep` (checked with `visudo -c`): `pulsesleep ALL=(root) NOPASSWD: /usr/bin/systemctl suspend` and `NOPASSWD: /usr/local/sbin/pulse-session`
- installs `/usr/local/sbin/pulse-session`, which accepts only `lock` or `logout` and acts on desktop (X11/Wayland) sessions through `loginctl`
- installs the read-only `/usr/local/bin/pulse-stats` (CPU, RAM, temperature, network from `/proc` and `/sys`)
- writes three `authorized_keys` lines, replacing older lines for the same keys:
  - `restrict,command="sudo /usr/bin/systemctl suspend" ssh-ed25519 … homelab-pulse-suspend`
  - `restrict,command="/usr/local/bin/pulse-stats" ssh-ed25519 … homelab-pulse-stats`
  - `restrict,command="sudo /usr/local/sbin/pulse-session \"$SSH_ORIGINAL_COMMAND\"" ssh-ed25519 … homelab-pulse-session`
- enables the SSH server
- with NetworkManager, turns on Wake-on-LAN for the wired card that has the default route
- prints the PC's IP and MAC: enter them on the machine's edit screen in the app, with SSH user `pulsesleep`

**Lock** and **Log out** appear on a computer's card once its SSH user is set. A PC set up before 1.2.0 needs the script run again. Locking relies on the desktop honouring `loginctl lock-session` (GNOME and KDE do). Logging out closes the session and loses unsaved work.

Then turn on **Wake on LAN** / **Power on by PCI-E** in the BIOS, and turn off **ErP / Deep sleep** if the board has it.

Run the same script on any other Linux machine to see its stats.

### Wake-on-LAN without NetworkManager

Find the card with `ip -br link`, then run `sudo ethtool -s <card> wol g`. To keep it after a reboot with systemd-networkd, add `/etc/systemd/network/50-wol.link`:

```ini
[Match]
MACAddress=aa:bb:cc:dd:ee:ff
[Link]
NamePolicy=kernel database onboard slot path
WakeOnLan=magic
```

Check with `sudo ethtool <card> | grep 'Wake-on:'`, which should say `g`.

## 2. Wake relay: relay setup script (optional)

At home the phone broadcasts the magic packet itself. Away from home, over the VPN, an always-on Debian or Ubuntu box (usually Proxmox) sends it. Paste the relay script into the Proxmox shell (**node → Shell**). It:

- installs `etherwake` and `sudo` if they're missing
- creates the locked system user `pulsewake`
- installs `/usr/local/sbin/pulse-wake`, which accepts exactly one MAC in `AA:BB:CC:DD:EE:FF` form, runs `etherwake -i <interface>` and prints `pulse-wake ok <MAC>`
- writes `/etc/sudoers.d/50-pulsewake`: `pulsewake ALL=(root) NOPASSWD: /usr/local/sbin/pulse-wake`
- installs `pulse-stats` and writes the wake and stats `authorized_keys` lines:
  - `restrict,command="sudo /usr/local/sbin/pulse-wake \"$SSH_ORIGINAL_COMMAND\"" ssh-ed25519 … homelab-pulse-wake`

The app sends the PC's MAC as the SSH command. There's no list of allowed MACs: anything on the LAN can already send a wake packet, so the strict format check is the boundary that matters. Adding a PC needs no change on the relay.

Put the IP it prints into **Settings → Wake and relay**. To see Proxmox's own stats, set its SSH user to `pulsewake` on its edit screen.

**Upgrading from v0.1:** the old relay line had one MAC built in and ignored the app. The app now insists on the `pulse-wake ok <MAC>` reply and says "The relay is outdated" until you run the relay script again.

## Testing

- App: a PC's edit screen → **Test wake through relay**.
- On the relay: `sudo -u pulsewake sudo /usr/local/sbin/pulse-wake AA:BB:CC:DD:EE:FF`
- Watch packets: `sudo tcpdump -ni any 'udp port 9 or ether proto 0x0842'`

## Host keys

The first time Pulse connects to a machine it remembers that machine's SSH host key. If the key changes (for example after a reinstall), Pulse refuses to connect and shows the new fingerprint. If you expected the change, tap **Reset host key** on the machine's edit screen, or **Reset relay host key** in Settings.

## Revoking

Delete the line from `authorized_keys`, or use **Setup and help → Replace the phone's keys** and run the scripts again.

## Services, tokens and the away address (1.1)

On a machine's edit screen, **Monitoring → Service status** shows one line from a service on it. Use a read-only token where the service allows it. Tokens stay on the phone, encrypted, and are not in backups.

The three formats differ. The app shows the format under the token box and refuses to save one that is clearly wrong.

| Service | Paste | Example |
|---|---|---|
| Proxmox | `user@realm!token-name=secret`: the user, `!`, the token's name, `=`, the secret | `pulse@pve!phone=<secret>` |
| OPNsense | `key:secret`: the two values from the downloaded key file, joined by a colon. Leave out the `key=` and `secret=` labels | `<key>:<secret>` |
| TrueNAS | the whole API key. It starts with the key's own number and a dash (`1-…`, `2-…`) | `1-<key>` |

- **Proxmox:** make a user (for example `pulse@pve`, no password) and a token with **Privilege Separation** on. Give both the user and the token the `PVEAuditor` role on `/`; with privilege separation the token reads nothing without its own grant. Add `PVEVMUser` to use the Start, Shutdown, Reboot and Stop buttons on the Guests screen. The secret is shown once.
- **OPNsense:** make a user with only the privileges `System: Gateways` (gateway status) and `Diagnostics: ARP Table` (names in **Scan network**), then use the key icon on its row to download the key file. `System: Gateways` is a page privilege, so it is not strictly read-only.
- **TrueNAS:** make a user with only the Readonly Admin role, then an API key for it (Credentials → Users → API Keys). It is read over the JSON-RPC WebSocket (`wss://host/api/current`), so it needs a recent TrueNAS; the old REST API (`/api/v2.0`) is not used.
- **https certificates:** a normal certificate is checked the normal way. A self-signed one is accepted the first time and remembered; if you replace it on purpose, tap **Forget remembered certificate** on that machine.
- **Address away from home:** a second address (for example the WireGuard IP) used for checks, stats, Guests, Actions and Suspend when the home address does not answer.
- **Docker:** the actions setup script adds `docker-ps`, `docker-prune`, and `docker-logs-<name>` and `docker-restart-<name>` for each container found. Run the script again to pick up new containers.
- **Alerts:** a failed machine is re-checked 30 seconds apart inside the same background run. The **Alerts** tab can silence alerts for 1, 4 or 24 hours; a machine still down afterwards alerts on the next check.

## One-tap actions

**Setup and help** has an Actions script for each machine (and one for the relay's user). It installs `pulse-run`, which runs a file you put in `/etc/homelab-pulse/actions` (owned by root, executable; line 2 is the description shown in the app). The phone can only send `list`, `show NAME` or `run NAME`; names are limited to letters, digits, `.`, `_` and `-`, and a run stops after 60 seconds. Turn on **One-tap actions** on the machine's edit screen, with its SSH user.

By default tapping an action asks first, showing what it will run. **Settings → Advanced → Ask before running actions** turns that off: a tap then runs the action as root at once, and holding it shows the same details.

## Dashboard, homelabs and the rest (1.1)

- **Metric tiles:** the top of the dashboard shows CPU and Memory as donuts (one colour per machine) and Hottest, Response, Download and Upload as tiles. Hold a tile, or tap the pencil button, to move tiles with the arrows, hide them, or add hidden ones back with **Add metric**.
- **Multiple homelabs** (off by default): **Settings → Advanced → Multiple homelabs**. Each homelab has its own machines, title and wake relay, for separate networks. Only the active one is shown and checked. A **Switch** button appears on the dashboard once there are two. Deleting a homelab deletes its machines, tokens and history.
- **App lock:** **Settings → Security**. Turning it on or off asks for your fingerprint or screen lock. The widget and the Quick Settings tiles are not locked.
- **Haptics:** **Settings → Appearance → Haptic feedback**. They follow Android's own touch feedback switch and strength.
- **Backup:** **Settings → Backup and restore** exports machines, homelabs and settings as JSON. Keys, tokens and pinned host keys stay on the phone.

