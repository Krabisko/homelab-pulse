#!/bin/sh
# Homelab Pulse: runs one named action from the actions folder. The folder belongs to root, so the phone can only pick a name from it.
# Called through sudo by the app's forced command with ONE argument: "list", "run NAME" or "show NAME" (prints the action's file).
dir=${PULSE_ACTIONS_DIR:-/etc/homelab-pulse/actions}
set -f # no globbing while the argument is split
set -- $1
set +f
case "$1" in
    list)
        for f in "$dir"/*; do
            [ -f "$f" ] && [ -x "$f" ] || continue
            printf '%s\t%s\n' "${f##*/}" "$(sed -n '2s/^# *//p' "$f")"
        done ;;
    run)
        case "$2" in '' | .* | *[!A-Za-z0-9._-]*) echo "bad name"; exit 2 ;; esac
        f="$dir/$2"
        [ -f "$f" ] && [ -x "$f" ] || { echo "no such action"; exit 2; }
        tmp=$(mktemp) || exit 2
        timeout 60 "$f" >"$tmp" 2>&1 </dev/null
        rc=$?
        head -c 20000 "$tmp"
        rm -f "$tmp"
        printf '\npulse-exit=%s\n' "$rc" ;;
    show)
        case "$2" in '' | .* | *[!A-Za-z0-9._-]*) echo "bad name"; exit 2 ;; esac
        f="$dir/$2"
        [ -f "$f" ] && [ -x "$f" ] || { echo "no such action"; exit 2; }
        head -c 20000 "$f" ;;
    *) echo "usage: list | run NAME | show NAME"; exit 2 ;;
esac
