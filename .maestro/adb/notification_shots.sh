#!/bin/sh
# Starts a 90-minute session and saves screenshots of the countdown notification
# in the pulled-down notification shade and on the lock screen, with the
# notification as the system reports it. Fails only when the countdown is not
# posted on its channel; the screenshots are for looking at.
# Usage: notification_shots.sh <output dir>
set -u
out="$1"
mkdir -p "$out"

maestro test .maestro/adb/start_long_session.yaml --test-output-dir "$out/start" || exit 1
sleep 3
adb shell dumpsys notification --noredact | tr -d '\r' > "$out/notifications.txt" || true

adb shell cmd statusbar expand-notifications
sleep 3
adb exec-out screencap -p > "$out/shade.png" || true
adb shell cmd statusbar collapse
sleep 2

adb shell input keyevent KEYCODE_SLEEP
sleep 3
adb shell input keyevent KEYCODE_WAKEUP
sleep 3
adb exec-out screencap -p > "$out/lock_screen.png" || true
adb shell wm dismiss-keyguard || true
sleep 2

grep -E "pkg=app\.timebox .*id=1 " "$out/notifications.txt" || true
if grep -q "app.timebox.countdown.v2" "$out/notifications.txt"; then
  echo "countdown posted on app.timebox.countdown.v2"
else
  echo "::error::countdown notification not found on app.timebox.countdown.v2"
  exit 1
fi
