#!/bin/sh
# Sends the system broadcasts that make the app schedule its reminders again,
# then exports the records and checks that the app received them.
set -u
apk="$1"
out="$2"
mkdir -p "$out"

maestro test .maestro/adb/start_long_session.yaml --test-output-dir "$out/start" || exit 1
adb shell dumpsys alarm | grep -A3 "app.timebox" > "$out/alarm_before.txt" || true

# Triggers whose command the emulator refuses are reported, not counted as failures.
expected="package_replaced"
echo "time zone change:"
if adb shell cmd alarm set-timezone Asia/Tokyo; then expected="$expected timezone_changed"; else echo "::warning::set-timezone refused"; fi
sleep 5
echo "time change (10 minutes forward):"
now=$(adb shell date +%s | tr -d '\r')
if adb shell cmd alarm set-time $(( (now + 600) * 1000 )); then expected="$expected time_changed"; else echo "::warning::set-time refused"; fi
sleep 5
echo "app update:"
adb install -r "$apk"
sleep 10
adb shell dumpsys alarm | grep -A3 "app.timebox" > "$out/alarm_after.txt" || true

maestro test .maestro/adb/export_records.yaml --test-output-dir "$out/export" || exit 1
file=$(adb shell ls -t /sdcard/Download/ | tr -d '\r' | grep '^timebox-.*\.txt$' | head -1)
adb shell cat "/sdcard/Download/$file" | tr -d '\r' | grep -E '"(broadcast|rescheduled|reminder_check|missed)"' > "$out/broadcasts.txt"
cat "$out/broadcasts.txt"

status=0
for trigger in $expected; do
  if grep -q "\"trigger\":\"$trigger\"" "$out/broadcasts.txt"; then
    echo "received: $trigger"
  else
    echo "::error::not received: $trigger"
    status=1
  fi
done
exit $status
