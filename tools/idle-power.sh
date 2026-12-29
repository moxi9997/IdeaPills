#!/bin/sh
# Two endpoints, no app interactions or battery resets. Run on an already idle phone.
set -eu
: "${ANDROID_SERIAL:?Specify the device serial}"
adb=${ADB:-adb}
quiet=0
if [ "${1:-}" = "--quiet" ]; then quiet=1; shift; fi
duration=${1:-120}
case "$duration" in ''|*[!0-9]*) exit 2;; esac
pkg=dev.flash.capsule
uid=$("$adb" shell dumpsys package "$pkg" | awk -F= '/^    userId=/{print $2;exit}' | tr -d '\r')
case "$uid" in ''|*[!0-9]*) echo "Package UID unavailable" >&2; exit 1;; esac
hz=$("$adb" shell getconf CLK_TCK | tr -d '\r')
echo "uid=$uid ticks_per_second=$hz"
sample() {
    query='p=dev.flash.capsule; pid=$(pidof $p); test -n "$pid" || exit 1
        cat /proc/uptime
        cat /proc/$pid/stat || exit 1'
    if [ "$quiet" = 0 ]; then
        query="$query"'
        dumpsys power | grep -E "mWakefulness=|mStayOn=|dev.flash.capsule"
        dumpsys meminfo "$pid" | grep -E "TOTAL PSS:|Views:|Activities:|Native Heap:|Graphics:"
        dumpsys activity services "$p" |grep ServiceRecord
        dumpsys window windows |grep "Window #.*CapsuleEdge" || :
        dumpsys alarm |grep -F dev.flash.capsule || :
        dumpsys batterystats --checkin "$p" |grep "^9,'"$uid"',l," |grep -E ",(awl|wua|pwi|pr|wl)," || :'
    fi
    readings=$("$adb" shell "$query")
    printf "%s\n" "$readings" | awk 'NR==1{print "uptime_s=" $1;next}
         NR==2 && $1~/^[0-9]+$/ && NF >= 22 {found=1;print "pid=" $1 " start_ticks=" $22 " cpu_ticks=" ($14+$15);next}
         {print}
         END {if (!found) exit 1}'
}
# Parse both endpoints before sleeping so later script edits cannot interrupt a run.
capture_interval() {
    sample
    sleep "$duration"
    echo "---"
    sample
}
capture_interval
