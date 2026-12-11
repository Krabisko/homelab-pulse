#!/bin/sh
# Homelab Pulse wake relay: sends a magic packet to the one MAC given as the only argument.
[ $# -eq 1 ] || { echo "pulse-wake: give exactly one MAC" >&2; exit 2; }
mac=$(printf '%s' "$1" | tr 'a-f' 'A-F')
case $mac in
    [0-9A-F][0-9A-F]:[0-9A-F][0-9A-F]:[0-9A-F][0-9A-F]:[0-9A-F][0-9A-F]:[0-9A-F][0-9A-F]:[0-9A-F][0-9A-F]) ;;
    *) echo "pulse-wake: expected a MAC like AA:BB:CC:DD:EE:FF" >&2; exit 2 ;;
esac
/usr/sbin/etherwake -i @NIC@ "$mac" || exit $?
echo "pulse-wake ok $mac"
