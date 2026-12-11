$( [ "$(id -u)" = 0 ] || echo sudo ) bash <<'PULSE_SETUP'
# Homelab Pulse wake relay setup (Proxmox or any Debian/Ubuntu box that's always on). Safe to re-run.
# Paste into the Proxmox shell (node > Shell) or any bash terminal.
set -euo pipefail
USER_NAME='@USER@'
WAKE_KEY='@WAKE_KEY@'
STATS_KEY='@STATS_KEY@'

die() { echo "Homelab Pulse: $*" >&2; exit 1; }
if [[ ! -x /usr/sbin/etherwake ]] || ! command -v visudo >/dev/null; then
    command -v apt-get >/dev/null || die "install etherwake and sudo, then run this again."
    apt-get install -y etherwake sudo </dev/null >/dev/null
fi
[[ -x /usr/sbin/etherwake ]] || die "etherwake is not at /usr/sbin/etherwake."

# 1. A locked system user: it can only log in with the app's keys.
if ! id "$USER_NAME" &>/dev/null; then
    useradd --system --create-home --home-dir "/var/lib/$USER_NAME" --shell /bin/sh \
        --comment "Homelab Pulse" "$USER_NAME"
    echo "Created user $USER_NAME"
fi
passwd -l "$USER_NAME" >/dev/null

# 2. The wake wrapper: it checks the MAC strictly, then runs etherwake.
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT
cat >"$tmp" <<'PULSE_WAKE'
@WAKE_SCRIPT@
PULSE_WAKE
install -m 0755 -o root -g root "$tmp" /usr/local/sbin/pulse-wake

# 3. The read-only stats command.
cat >"$tmp" <<'PULSE_STATS'
@STATS_SCRIPT@
PULSE_STATS
install -m 0755 -o root -g root "$tmp" /usr/local/bin/pulse-stats

# 4. sudo: the wake wrapper and nothing else.
printf '%s\n' "# Homelab Pulse: $USER_NAME may send wake packets, nothing else." \
    "$USER_NAME ALL=(root) NOPASSWD: /usr/local/sbin/pulse-wake" >"$tmp"
visudo -cf "$tmp" >/dev/null
install -m 0440 -o root -g root "$tmp" "/etc/sudoers.d/50-$USER_NAME"

# 5. authorized_keys: each key may run exactly one command. Old lines for the same keys are replaced.
home=$(getent passwd "$USER_NAME" | cut -d: -f6)
install -d -m 0700 -o "$USER_NAME" -g "$USER_NAME" "$home/.ssh"
ak="$home/.ssh/authorized_keys"
touch "$ak"
grep -vF -e "$(cut -d' ' -f2 <<<"$WAKE_KEY")" -e "$(cut -d' ' -f2 <<<"$STATS_KEY")" "$ak" >"$tmp" || true
printf '%s\n' 'restrict,command="sudo /usr/local/sbin/pulse-wake \"$SSH_ORIGINAL_COMMAND\""'" $WAKE_KEY" \
    "restrict,command=\"/usr/local/bin/pulse-stats\" $STATS_KEY" >>"$tmp"
install -m 0600 -o "$USER_NAME" -g "$USER_NAME" "$tmp" "$ak"

ip=$(ip -4 -o addr show dev "$(ip route show default | awk 'NR==1 {print $5}')" | awk 'NR==1 {print $4}' | cut -d/ -f1)
echo
echo "Done. In Homelab Pulse > Settings > Wake relay, set:"
echo "  Relay IP: $ip"
echo "  SSH user: $USER_NAME"
PULSE_SETUP
