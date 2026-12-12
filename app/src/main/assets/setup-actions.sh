$( [ "$(id -u)" = 0 ] || echo sudo ) bash <<'PULSE_SETUP'
# Homelab Pulse actions setup: one-tap commands you define on this machine. Safe to re-run.
# Run in a bash terminal. Everything below runs as root once.
set -euo pipefail
USER_NAME='@USER@'
RUN_KEY='@RUN_KEY@'

die() { echo "Homelab Pulse: $*" >&2; exit 1; }
command -v visudo >/dev/null || die "install sudo first."
command -v timeout >/dev/null || die "the timeout command (coreutils) is missing."
command -v sshd >/dev/null || [[ -x /usr/sbin/sshd ]] || die "install the OpenSSH server first (openssh or openssh-server)."

# 1. The same locked system user as the other setup scripts (made here if it does not exist yet).
if ! id "$USER_NAME" &>/dev/null; then
    useradd --system --create-home --home-dir "/var/lib/$USER_NAME" --shell /bin/sh \
        --comment "Homelab Pulse" "$USER_NAME"
    echo "Created user $USER_NAME"
fi
passwd -l "$USER_NAME" >/dev/null

# 2. The runner: it only starts files from /etc/homelab-pulse/actions, picked by name.
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT
cat >"$tmp" <<'PULSE_RUN'
@RUN_SCRIPT@
PULSE_RUN
install -m 0755 -o root -g root "$tmp" /usr/local/sbin/pulse-run
install -d -m 0755 -o root -g root /etc/homelab-pulse/actions
if [[ -z $(ls -A /etc/homelab-pulse/actions) ]]; then
    printf '%s\n' '#!/bin/sh' '# Show how long this machine has been up' 'uptime' >/etc/homelab-pulse/actions/uptime
    chmod 0755 /etc/homelab-pulse/actions/uptime
fi

# Docker: one list, one prune, and logs and restart for each container that exists now (re-run to add new ones).
if command -v docker >/dev/null; then
    a=/etc/homelab-pulse/actions
    mk() { [[ -e $a/$1 ]] || { printf '%s\n' '#!/bin/sh' "# $2" "$3" >"$a/$1"; chmod 0755 "$a/$1"; }; }
    mk docker-ps "List all containers and their state" "docker ps -a --format 'table {{.Names}}\t{{.Status}}'"
    mk docker-prune "Remove dangling images" "docker image prune -f"
    for n in $(docker ps -a --format '{{.Names}}'); do
        mk "docker-logs-$n" "Last 200 log lines of $n" "docker logs --tail 200 $n 2>&1"
        mk "docker-restart-$n" "Restart container $n" "docker restart $n"
    done
fi

# 3. sudo: the runner and nothing else.
printf '%s\n' "# Homelab Pulse: $USER_NAME may run the actions runner, nothing else." \
    "$USER_NAME ALL=(root) NOPASSWD: /usr/local/sbin/pulse-run *" >"$tmp"
visudo -cf "$tmp" >/dev/null
install -m 0440 -o root -g root "$tmp" "/etc/sudoers.d/51-$USER_NAME-actions"

# 4. authorized_keys: this key may run exactly the runner. An old line for the same key is replaced.
home=$(getent passwd "$USER_NAME" | cut -d: -f6)
install -d -m 0700 -o "$USER_NAME" -g "$USER_NAME" "$home/.ssh"
ak="$home/.ssh/authorized_keys"
touch "$ak"
grep -vF "$(cut -d' ' -f2 <<<"$RUN_KEY")" "$ak" >"$tmp" || true
printf '%s\n' 'restrict,command="sudo /usr/local/sbin/pulse-run \"$SSH_ORIGINAL_COMMAND\""'" $RUN_KEY" >>"$tmp"
install -m 0600 -o "$USER_NAME" -g "$USER_NAME" "$tmp" "$ak"

echo
echo "Done. In Homelab Pulse, turn on Actions on this machine's edit screen (SSH user: $USER_NAME)."
echo "Add your own actions as executable files in /etc/homelab-pulse/actions."
echo "The second line of a file, starting with #, is shown as its description."
PULSE_SETUP
