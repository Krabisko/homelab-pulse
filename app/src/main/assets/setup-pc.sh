$( [ "$(id -u)" = 0 ] || echo sudo ) bash <<'PULSE_SETUP'
# Homelab Pulse PC setup: suspend, lock, log out and stats over SSH, Wake-on-LAN. Safe to re-run.
# Run in a bash terminal. Everything below runs as root once.
set -euo pipefail
USER_NAME='@USER@'
SUSPEND_KEY='@SUSPEND_KEY@'
STATS_KEY='@STATS_KEY@'
SESSION_KEY='@SESSION_KEY@'

die() { echo "Homelab Pulse: $*" >&2; exit 1; }
[[ -d /run/systemd/system ]] || die "this script needs systemd."
SYSTEMCTL=$(command -v systemctl)
command -v visudo >/dev/null || die "install sudo first."
command -v sshd >/dev/null || [[ -x /usr/sbin/sshd ]] || die "install the OpenSSH server first (openssh or openssh-server)."

# 1. A locked system user: it can only log in with the app's keys.
if ! id "$USER_NAME" &>/dev/null; then
    useradd --system --create-home --home-dir "/var/lib/$USER_NAME" --shell /bin/sh \
        --comment "Homelab Pulse" "$USER_NAME"
    echo "Created user $USER_NAME"
fi
passwd -l "$USER_NAME" >/dev/null

# 2. sudo: suspend, lock and log out, nothing else.
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT
printf '%s\n' "# Homelab Pulse: $USER_NAME may suspend, lock and log out this PC, nothing else." \
    "$USER_NAME ALL=(root) NOPASSWD: $SYSTEMCTL suspend" \
    "$USER_NAME ALL=(root) NOPASSWD: /usr/local/sbin/pulse-session" >"$tmp"
visudo -cf "$tmp" >/dev/null
install -m 0440 -o root -g root "$tmp" "/etc/sudoers.d/50-$USER_NAME"

# 3. The lock / log out wrapper and the read-only stats command.
cat >"$tmp" <<'PULSE_SESSION'
@SESSION_SCRIPT@
PULSE_SESSION
install -m 0755 -o root -g root "$tmp" /usr/local/sbin/pulse-session

cat >"$tmp" <<'PULSE_STATS'
@STATS_SCRIPT@
PULSE_STATS
install -m 0755 -o root -g root "$tmp" /usr/local/bin/pulse-stats

# 4. authorized_keys: each key may run exactly one command. Old lines for the same keys are replaced.
home=$(getent passwd "$USER_NAME" | cut -d: -f6)
install -d -m 0700 -o "$USER_NAME" -g "$USER_NAME" "$home/.ssh"
ak="$home/.ssh/authorized_keys"
touch "$ak"
grep -vF -e "$(cut -d' ' -f2 <<<"$SUSPEND_KEY")" -e "$(cut -d' ' -f2 <<<"$STATS_KEY")" \
    -e "$(cut -d' ' -f2 <<<"$SESSION_KEY")" "$ak" >"$tmp" || true
printf '%s\n' "restrict,command=\"sudo $SYSTEMCTL suspend\" $SUSPEND_KEY" \
    "restrict,command=\"/usr/local/bin/pulse-stats\" $STATS_KEY" \
    "restrict,command=\"sudo /usr/local/sbin/pulse-session \\\"\$SSH_ORIGINAL_COMMAND\\\"\" $SESSION_KEY" >>"$tmp"
install -m 0600 -o "$USER_NAME" -g "$USER_NAME" "$tmp" "$ak"

# 5. SSH server on.
for unit in sshd ssh; do "$SYSTEMCTL" enable --now "$unit" </dev/null &>/dev/null && break; done

# 6. Wake-on-LAN on the wired card that has the default route.
dev=$(ip route show default | awk 'NR==1 {print $5}')
[[ -n $dev ]] || die "no network connection found."
if [[ -d /sys/class/net/$dev/wireless ]]; then
    echo "Warning: $dev is Wi-Fi. Wake-on-LAN needs a network cable."
elif "$SYSTEMCTL" is-active --quiet NetworkManager; then
    conn=$(nmcli -g GENERAL.CONNECTION device show "$dev")
    nmcli connection modify "$conn" 802-3-ethernet.wake-on-lan magic </dev/null
    nmcli device reapply "$dev" </dev/null >/dev/null
    echo "Wake-on-LAN turned on for $dev ($conn)"
else
    echo "Turn on Wake-on-LAN for $dev yourself: see 'Wake-on-LAN without NetworkManager' in the app's Setup and help."
fi

mac=$(tr 'a-f' 'A-F' <"/sys/class/net/$dev/address")
ip=$(ip -4 -o addr show dev "$dev" | awk 'NR==1 {print $4}' | cut -d/ -f1)
echo
echo "Done. In Homelab Pulse, add this PC with:"
echo "  IP address:  $ip"
echo "  MAC address: $mac"
echo "  SSH user:    $USER_NAME"
echo "Also turn on Wake on LAN (Power on by PCI-E) in the BIOS if you haven't."
PULSE_SETUP
