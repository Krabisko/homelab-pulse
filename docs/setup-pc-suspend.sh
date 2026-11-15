#!/usr/bin/env bash
# Sets up the desktop PC so Homelab Pulse can suspend it over SSH, and nothing else.
#
#   sudo ./setup-pc-suspend.sh                       # user, sudoers rule, sshd hardening
#   sudo ./setup-pc-suspend.sh 'ssh-ed25519 AAAA… homelab-pulse-suspend'
#                                                     # same, plus install the app's public key
#
# Safe to re-run. Every file is validated before it is put in place.
set -euo pipefail

USER_NAME=pulsesleep
SYSTEMCTL=/usr/bin/systemctl
SUDOERS_FILE=/etc/sudoers.d/50-pulsesleep
SSHD_FILE=/etc/ssh/sshd_config.d/50-pulsesleep.conf
PUBKEY="${1:-}"

[[ $EUID -eq 0 ]] || { echo "Run with sudo." >&2; exit 1; }

# 1. System user with a locked password: it can only ever log in with the app's key.
if ! id "$USER_NAME" &>/dev/null; then
    useradd --system --create-home --home-dir "/var/lib/$USER_NAME" --shell /bin/sh \
        --comment "Homelab Pulse suspend" "$USER_NAME"
    echo "Created user $USER_NAME"
fi
passwd -l "$USER_NAME" >/dev/null

# 2. sudoers: exactly one command, no password, no arguments beyond "suspend".
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT
cat >"$tmp" <<EOF
# Homelab Pulse: allow $USER_NAME to suspend this PC and nothing else.
$USER_NAME ALL=(root) NOPASSWD: $SYSTEMCTL suspend
EOF
visudo -cf "$tmp" >/dev/null
install -m 0440 -o root -g root "$tmp" "$SUDOERS_FILE"
echo "Installed $SUDOERS_FILE"

# 3. sshd: key-only, no shell features, for this user only.
cat >"$tmp" <<EOF
# Homelab Pulse suspend account: public key only, no TTY or forwarding.
Match User $USER_NAME
    AuthenticationMethods publickey
    PasswordAuthentication no
    KbdInteractiveAuthentication no
    PermitTTY no
    AllowTcpForwarding no
    AllowAgentForwarding no
    AllowStreamLocalForwarding no
    X11Forwarding no
    PermitTunnel no
EOF
install -m 0644 -o root -g root "$tmp" "$SSHD_FILE"
sshd -t
echo "Installed $SSHD_FILE"

# 4. authorized_keys. The forced command means this key can only run the suspend.
home=$(getent passwd "$USER_NAME" | cut -d: -f6)
install -d -m 0700 -o "$USER_NAME" -g "$USER_NAME" "$home/.ssh"
ak="$home/.ssh/authorized_keys"
[[ -f $ak ]] || install -m 0600 -o "$USER_NAME" -g "$USER_NAME" /dev/null "$ak"
if [[ -n $PUBKEY ]]; then
    [[ $PUBKEY =~ ^ssh-ed25519\ [A-Za-z0-9+/=]+(\ .*)?$ ]] || { echo "That doesn't look like an ssh-ed25519 public key." >&2; exit 1; }
    line="restrict,command=\"sudo $SYSTEMCTL suspend\" $PUBKEY"
    keyblob=$(awk '{print $2}' <<<"$PUBKEY")
    if grep -qF "$keyblob" "$ak"; then
        echo "Key already in $ak"
    else
        echo "$line" >>"$ak"
        echo "Added the app's key to $ak"
    fi
fi

systemctl reload sshd
echo
echo "Done. Check with:  sudo -l -U $USER_NAME"
[[ -n $PUBKEY ]] || echo "Later, re-run with the app's public key (Settings → Suspend key) to finish."
