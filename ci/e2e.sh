#!/usr/bin/env bash
# Emulyatorda to'liq sinov: juftlash, video, bosish, qayta ulanish va reboot.
set -uo pipefail
APP=uz.qos1mov.arvox
mkdir -p log
fail() {
  echo "FAILED: $1" | tee -a log/result.txt
  adb logcat -d -v time '*:W' | tail -n 400 > log/logcat.txt
  adb exec-out screencap -p > log/failed.png || true
  exit 1
}
wait_port() {
  # 47655 = BA27
  for _ in $(seq 1 90); do
    adb shell cat /proc/net/tcp /proc/net/tcp6 2>/dev/null | grep -qi ':BA27 .* 0A ' && return 0
    sleep 2
  done
  return 1
}

adb install -r -g apk/app-debug.apk || fail install
adb install -r -g apk/app-debug-androidTest.apk || fail install-test
adb shell am start -W -n $APP/.MainActivity
sleep 8
adb exec-out screencap -p > log/home.png
adb shell pidof $APP > /dev/null || fail launch
adb shell appops set $APP PROJECT_MEDIA allow
adb logcat -c
timeout 420 adb shell am instrument -w $APP.test/androidx.test.runner.AndroidJUnitRunner | tee log/instrument.txt
grep -q '^OK (' log/instrument.txt || fail end-to-end

adb shell settings put secure enabled_accessibility_services $APP/$APP.host.TouchService
adb shell settings put secure accessibility_enabled 1
wait_port || fail service-before-reboot
adb reboot
sleep 10
adb wait-for-device
for _ in $(seq 1 90); do
  [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
  sleep 2
done
adb shell input keyevent 82
wait_port || fail reboot
adb shell am start -W -n $APP/.MainActivity
sleep 10
adb exec-out screencap -p > log/dashboard.png
adb shell pidof $APP > /dev/null || fail launch-after-reboot
echo OK | tee log/result.txt
