# Setup

The app walks you through setup: **dashboard → ? (Setup and help)**. This page is the same guide, plus what the scripts do.

Pulse never stores a password. It makes three Ed25519 keys on the phone (wake, suspend, stats). On each machine every key is locked to **one forced command**, so a stolen phone key can only wake PCs, suspend a PC, or read its stats.

## 1. Each PC: PC setup script

In the app, open **Setup and help → Set up each PC**, then **Copy** or **Share** the script. Paste the whole thing into a bash terminal on the PC. It asks for your password once (`sudo`) and is safe to run again.

It needs systemd, sudo and the OpenSSH server. It:

- creates the locked system user `pulsesleep`
- writes `/etc/sudoers.d/50-pulsesleep` (checked with `visudo -c`): `pulsesleep ALL=(root) NOPASSWD: /usr/bin/systemctl suspend`
- installs the read-only `/usr/local/bin/pulse-stats` (CPU, RAM, temperature, network from `/proc` and `/sys`)
- writes two `authorized_keys` lines, replacing older lines for the same keys:
  - `restrict,command="sudo /usr/bin/systemctl suspend" ssh-ed25519 … homelab-pulse-suspend`
  - `restrict,command="/usr/local/bin/pulse-stats" ssh-ed25519 … homelab-pulse-stats`
- enables the SSH server
- with NetworkManager, turns on Wake-on-LAN for the wired card that has the default route
- prints the PC's IP and MAC: enter them on the machine's edit screen in the app, with SSH user `pulsesleep`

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

Put the IP it prints into **Settings → Wake relay**. To see Proxmox's own stats, set its SSH user to `pulsewake` on its edit screen.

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

- **Proxmox:** an API token as `user@pam!name=secret`. Role `PVEAuditor` reads guests; add `PVEVMUser` to use the Start, Shutdown, Reboot and Stop buttons on the Guests screen.
- **OPNsense:** an API key and secret as `key:secret` (System → Access → Users). Also names devices in **Scan network**.
- **TrueNAS:** an API key from a user with the Readonly Admin role. It is read over the JSON-RPC WebSocket (`wss://host/api/current`), so it needs a recent TrueNAS; the old REST API (`/api/v2.0`) is not used.
- **https certificates:** a normal certificate is checked the normal way. A self-signed one is accepted the first time and remembered; if you replace it on purpose, tap **Forget remembered certificate** on that machine.
- **Address away from home:** a second address (for example the WireGuard IP) used for checks, stats, Guests, Actions and Suspend when the home address does not answer.
- **Docker:** the actions setup script adds `docker-ps`, `docker-prune`, and `docker-logs-<name>` and `docker-restart-<name>` for each container found. Run the script again to pick up new containers.
- **Alerts:** a failed machine is re-checked 30 seconds apart inside the same background run. The **Alerts** tab can silence alerts for 1, 4 or 24 hours; a machine still down afterwards alerts on the next check.
