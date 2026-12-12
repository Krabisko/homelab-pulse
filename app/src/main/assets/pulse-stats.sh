#!/bin/sh
# Homelab Pulse: prints one line of CPU, RAM, temperature and network stats. Read-only.
dev=$(ip route show default 2>/dev/null | awk 'NR==1 {print $5}')
cpu() { awk '/^cpu /{t=0; for (i = 2; i <= NF; i++) t += $i; print t, $5 + $6}' /proc/stat; }
net() {
    n=""
    [ -n "$dev" ] && n=$(sed -n "s/^ *$dev: *//p" /proc/net/dev | awk '{print $1, $9}')
    echo "${n:-0 0}"
}
set -- $(cpu); t1=$1; i1=$2; n1=$(net)
sleep 1
set -- $(cpu); t2=$1; i2=$2; n2=$(net)
cpu=$(awk -v a="$t1" -v b="$t2" -v c="$i1" -v d="$i2" \
    'BEGIN { dt = b - a; printf "%.1f", (dt > 0 ? 100 * (dt - (d - c)) / dt : 0) }')
set -- $n1 $n2; rx=$(($3 - $1)); tx=$(($4 - $2))
set -- $(awk '/^MemTotal:/ {t = $2} /^MemAvailable:/ {a = $2} END {print t - a, t}' /proc/meminfo)
mem="mem_used=$1 mem_total=$2"
temp=""
for h in /sys/class/hwmon/hwmon*; do
    case $(cat "$h/name" 2>/dev/null) in
        coretemp | k10temp | zenpower | cpu_thermal)
            [ -r "$h/temp1_input" ] && temp=$(($(cat "$h/temp1_input") / 1000)) && break ;;
    esac
done
if [ -z "$temp" ]; then
    for z in /sys/class/thermal/thermal_zone*; do
        [ "$(cat "$z/type" 2>/dev/null)" = x86_pkg_temp ] && temp=$(($(cat "$z/temp") / 1000)) && break
    done
fi
echo "cpu=$cpu $mem${temp:+ temp=$temp} rx=$rx tx=$tx"
# Line 2 (static hardware summary, read by newer apps; older ones read line 1 only).
model=$(sed -n 's/^model name[^:]*: *//p;s/^Model[^:]*: *//p' /proc/cpuinfo | head -n 1)
[ -z "$model" ] && model=$(tr -d '\0' </proc/device-tree/model 2>/dev/null)
model=$(echo "$model" | sed 's/([RrMmTt]*)//g; s/ CPU//; s/ @.*//; s/  */ /g; s/ *$//')
threads=$(grep -c '^processor' /proc/cpuinfo)
disk=$(df -BG / 2>/dev/null | awk 'NR==2 {gsub("G", "", $2); print $2}')
echo "specs=${model:-CPU} · ${threads} threads${disk:+ · ${disk} GB disk}"
