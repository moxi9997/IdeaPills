#!/bin/sh
# Start after pressing HOME. Use --details for heap and view counts, --once for one sample.
set -eu
details=0
targets="0 10 60 130 300"
for option in "$@"; do
    case "$option" in
        --details) details=1 ;;
        --once) targets=0 ;;
        *) echo "Usage: $0 [--details] [--once]" >&2; exit 2 ;;
    esac
done
: "${ANDROID_SERIAL:?Set ANDROID_SERIAL to the test device serial}"
adb="${ADB:-adb}"
pkg="${PACKAGE:-dev.flash.capsule}"
case "$pkg" in dev.flash.capsule|dev.flash.capsule.empty|dev.flash.capsule.bench) ;; *) exit 2 ;; esac
initial=$("$adb" shell pidof "$pkg" | tr -d '\r')
header='seconds,pid,state,pss_kib,pss_mib'
padding=''
if [ "$details" = 1 ]; then
    header="$header,java_kib,native_kib,graphics_kib,activities,views,roots"
    padding=',,,,,,'
fi
printf '%s\n' "$header"
start=$(date +%s)
for target in $targets; do
    wait_s=$((start + target - $(date +%s)))
    if [ "$wait_s" -gt 0 ]; then sleep "$wait_s"; fi
    elapsed=$(($(date +%s) - start))
    pid=$("$adb" shell pidof "$pkg" | tr -d '\r')
    if [ -z "$pid" ]; then
        printf '%s,,no_process,,%s\n' "$elapsed" "$padding"
        break
    fi
    if [ "$pid" != "$initial" ]; then
        printf '%s,%s,pid_changed,,%s\n' "$elapsed" "$pid" "$padding"
        break
    fi
    focus=$("$adb" shell dumpsys window | grep 'mCurrentFocus=' || true)
    case "$focus" in
        *"$pkg"*) state=focused ;;
        ''|*'=null'*) state=unknown ;;
        *) state=unfocused ;;
    esac
    "$adb" shell dumpsys meminfo "$pid" |
        LC_ALL=C awk -v pid="$pid" -v t="$elapsed" -v state="$state" -v details="$details" '
        {sub(/\r$/, "")}
        /TOTAL PSS:/ && $3 ~ /^[0-9]+$/ {pss=$3; found=1}
        $1=="Java" && $2=="Heap:" {java=$3}
        $1=="Native" && $2=="Heap:" {native=$3}
        $1=="Graphics:" {graphics=$2}
        /Views:|Activities:/ {
            for (i=1; i<NF; i++) {
                if ($i=="Activities:") activities=$(i+1)
                if ($i=="Views:") views=$(i+1)
                if ($i=="ViewRootImpl:") roots=$(i+1)
            }
        }
        END {
            if (!found) {print "No PSS reading" > "/dev/stderr"; exit 1}
            printf "%d,%s,%s,%d,%.2f",t,pid,state,pss,pss/1024
            if (details) printf ",%s,%s,%s,%s,%s,%s",java,native,graphics,activities,views,roots
            print ""
        }'
done
