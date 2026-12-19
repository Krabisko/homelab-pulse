#!/bin/sh
# Homelab Pulse: lock or log out the desktop sessions on this PC. Accepts exactly "lock" or "logout".
case "$#:$1" in
    1:lock) op=lock-session ;;
    1:logout) op=terminate-session ;;
    *) echo "pulse-session: expected lock or logout" >&2; exit 2 ;;
esac
n=0
for s in $(loginctl list-sessions --no-legend | awk '{print $1}'); do
    # Graphical user sessions only: not SSH, not the login screen.
    # shortcut: a desktop started by hand from a text console reports "tty" and is skipped.
    case $(loginctl show-session "$s" -p Type --value) in x11|wayland) ;; *) continue ;; esac
    case $(loginctl show-session "$s" -p Class --value) in user*) ;; *) continue ;; esac
    loginctl "$op" "$s" && n=$((n + 1))
done
[ "$n" -gt 0 ] || { echo "pulse-session: nobody is signed in to a desktop" >&2; exit 1; }
echo "pulse-session ok $1"
