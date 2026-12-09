#!/bin/sh
# Runs the Maestro flows with the emulator clock set in Asia/Taipei:
# every flow at 10:00, except the ones listed in LATE, which run at 21:30.
set -u
out="$1"
LATE="bedtime_bar_after_nine.yaml"

mkdir -p "$out/early" "$out/late"
adb shell settings put global auto_time 0
adb shell settings put global auto_time_zone 0
adb shell cmd alarm set-timezone Asia/Taipei || exit 1

set_clock() {
  day=$(TZ=Asia/Taipei date +%F)
  ms=$(( $(TZ=Asia/Taipei date -d "$day $1" +%s) * 1000 ))
  adb shell cmd alarm set-time "$ms" || return 1
  sleep 2
  echo "emulator clock: $(adb shell date | tr -d '\r')"
}

for f in .maestro/*.yaml; do
  name=$(basename "$f")
  case " $LATE " in
    *" $name "*) cp "$f" "$out/late/" ;;
    *) cp "$f" "$out/early/" ;;
  esac
done

status=0
set_clock 10:00 || exit 1
maestro test "$out/early" --format junit --output "$out/report.xml" --test-output-dir "$out/output" || status=1

set_clock 21:30 || exit 1
maestro test "$out/late" --format junit --output "$out/report-late.xml" --test-output-dir "$out/output-late" || status=1

set_clock 10:00 || exit 1
exit $status
