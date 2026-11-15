# Server-side setup

Pulse never stores a password. It creates two Ed25519 keys on the phone. Each key is locked on its server to **one forced command**, so a stolen phone key can only wake the PC or suspend the PC, nothing else.

You'll find both `authorized_keys` lines under **Settings → SSH keys** in the app. Use **Copy** or **Share** to get them onto each machine.

---

## 1. Proxmox: wake relay

Needed for waking the PC while you're on VPN or mobile data. On home Wi-Fi the phone broadcasts the packet itself.

Proxmox VE doesn't ship `sudo` (you log in as root), so install it along with etherwake. It also provides `visudo`.

```bash
apt install etherwake sudo
useradd -m -s /bin/sh pulsewake
install -d -m 700 -o pulsewake -g pulsewake /home/pulsewake/.ssh
```

Allow exactly one root command. Run `visudo -f /etc/sudoers.d/pulsewake`:

```
pulsewake ALL=(root) NOPASSWD: /usr/sbin/etherwake -i vmbr0 AA\:BB\:CC\:DD\:EE\:FF
```

Sudoers needs a backslash before each `:` in the MAC, or `visudo` reports a syntax error. Only this file needs them; the `authorized_keys` line keeps plain colons.

Paste the **Wake key** line from the app into `/home/pulsewake/.ssh/authorized_keys`. It looks like this:

```
restrict,command="sudo /usr/sbin/etherwake -i vmbr0 AA:BB:CC:DD:EE:FF" ssh-ed25519 AAAA… homelab-pulse-wake
```

```bash
chown pulsewake:pulsewake /home/pulsewake/.ssh/authorized_keys
chmod 600 /home/pulsewake/.ssh/authorized_keys
```

The MAC and NIC in the sudoers line must match the app's line character for character. MAC letters are uppercase. If your PC is on another bridge or VLAN interface, replace `vmbr0` in both places.

Test it from the app with **Settings → Send a wake through Proxmox now**.

## 2. Desktop PC: suspend (Arch)

```bash
sudo useradd -m -s /bin/sh pulsesleep
sudo install -d -m 700 -o pulsesleep -g pulsesleep /home/pulsesleep/.ssh
sudo systemctl enable --now sshd
```

Run `sudo visudo -f /etc/sudoers.d/pulsesleep`:

```
pulsesleep ALL=(root) NOPASSWD: /usr/bin/systemctl suspend
```

Paste the **Suspend key** line into `/home/pulsesleep/.ssh/authorized_keys`:

```
restrict,command="sudo /usr/bin/systemctl suspend" ssh-ed25519 AAAA… homelab-pulse-suspend
```

```bash
sudo chown pulsesleep:pulsesleep /home/pulsesleep/.ssh/authorized_keys
sudo chmod 600 /home/pulsesleep/.ssh/authorized_keys
```

If `sshd_config` has `AllowUsers` or `AllowGroups`, add `pulsesleep`. Leave `PasswordAuthentication` off.

## 3. Wake-on-LAN on the PC

1. In the BIOS/UEFI, enable **Wake on LAN** / **Power on by PCI-E**. Disable **ErP / Deep sleep** if the board has it.
2. Find the NIC: `ip -br link`. Check support: `sudo ethtool enp5s0 | grep Wake-on` (shows something like `Supports Wake-on: pumbg`).
3. Make it persistent.

   **NetworkManager**:
   ```bash
   nmcli c show            # find the wired connection name
   sudo nmcli c modify "Wired connection 1" 802-3-ethernet.wake-on-lan magic
   ```

   **systemd-networkd**: create `/etc/systemd/network/50-wol.link`:
   ```ini
   [Match]
   MACAddress=aa:bb:cc:dd:ee:ff
   [Link]
   NamePolicy=kernel database onboard slot path
   WakeOnLan=magic
   ```
4. Reboot, then check: `sudo ethtool enp5s0 | grep 'Wake-on:'` should say `Wake-on: g`.

To watch the magic packet arrive while you test (on the PC or any LAN box):

```bash
sudo tcpdump -ni any 'udp port 9 or ether proto 0x0842'
```

## Host keys

The first time Pulse connects to Proxmox or the PC, it remembers that machine's SSH host key. If the key changes later (for example after a reinstall), Pulse refuses to connect and shows the new fingerprint. Once you've confirmed the change is expected, use **Settings → Reset Proxmox key / Reset PC key**.

## Revoking

Delete the line from `authorized_keys`, or tap **New key** in the app, which makes a fresh key that you then have to re-paste.
