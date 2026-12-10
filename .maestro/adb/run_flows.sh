#!/bin/sh
# Runs one shard of the Maestro flows with the emulator clock set in Asia/Taipei:
# every flow at 10:00, except the ones listed in LATE, which run at 21:30.
# Flows that pick a file in the system file picker (restore_*) run one at a
# time, each after the app's files are removed from Download, so the newest
# file in the picker is the one the flow saved.
# Usage: run_flows.sh <output dir> <shard number, 1-based> <shard count>
# The flows, sorted by file name, are dealt to the shards in turn.
set -u
out="$1"
shard="${2:-1}"
shards="${3:-1}"
LATE="bedtime_bar_after_nine.yaml"

mkdir -p "$out/early" "$out/late" "$out/pick"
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

i=0
for f in $(ls .maestro/*.yaml | LC_ALL=C sort); do
  i=$((i + 1))
  [ $(( (i - 1) % shards + 1 )) -eq "$shard" ] || continue
  name=$(basename "$f")
  case " $LATE " in
    *" $name "*) cp "$f" "$out/late/" ;;
    *)
      case "$name" in
        restore_*) cp "$f" "$out/pick/" ;;
        *) cp "$f" "$out/early/" ;;
      esac
      ;;
  esac
done
echo "shard $shard of $shards: $(ls "$out/early" | wc -l) flows at 10:00, $(ls "$out/pick" | wc -l) file-picker flows at 10:00, $(ls "$out/late" | wc -l) at 21:30"

clear_downloads() {
  adb shell 'rm -rf "/sdcard/Download/時間盒備份" /sdcard/Download/時間盒紀錄-* /sdcard/Download/timebox-*'
  echo "Download after clearing: $(adb shell ls /sdcard/Download/ | tr -d '\r' | tr '\n' ' ')"
}

status=0
if [ -n "$(ls "$out/early")" ]; then
  set_clock 10:00 || exit 1
  maestro test "$out/early" --format junit --output "$out/report.xml" --test-output-dir "$out/output" || status=1
fi

for f in $(ls "$out/pick" | LC_ALL=C sort); do
  name="${f%.yaml}"
  clear_downloads
  set_clock 10:00 || exit 1
  maestro test "$out/pick/$f" --format junit --output "$out/report-$name.xml" --test-output-dir "$out/output-$name" || status=1
done

if [ -n "$(ls "$out/late")" ]; then
  set_clock 21:30 || exit 1
  maestro test "$out/late" --format junit --output "$out/report-late.xml" --test-output-dir "$out/output-late" || status=1
fi

set_clock 10:00 || exit 1
exit $status
