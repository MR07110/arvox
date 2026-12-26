#!/usr/bin/env bash
# Emulyatorda to'liq sinov: juftlash, video, bosish, qayta ulanish va reboot.
set -uo pipefail
APP=uz.qos1mov.arvox
PORT=47655
mkdir -p log
shot() { adb exec-out screencap -p > "log/$1.png"; }
fail() {
  echo "FAILED: $1" | tee -a log/result.txt
  adb logcat -d -v time '*:I' | tail -n 1500 > log/logcat.txt
  adb shell dumpsys accessibility > log/accessibility.txt
  shot failed || true
  exit 1
}
# Arvox serveri ulangan zahoti 16 bayt yuboradi: port ochiq bo'lishining o'zi yetmaydi, javob ham kerak.
answers() {
  adb forward tcp:$PORT tcp:$PORT > /dev/null 2>&1 || return 1
  [ "$(timeout 4 bash -c "exec 3<>/dev/tcp/127.0.0.1/$PORT && head -c 16 <&3 | wc -c" 2>/dev/null | tr -d ' ')" = 16 ]
}
wait_server() {
  for _ in $(seq 1 90); do
    answers && return 0
    sleep 2
  done
  return 1
}
# Joylar ekranning mingdan bir ulushida.
read -r W H < <(adb shell wm size | tr -d '\r' | sed -n 's/^Physical size: \([0-9]*\)x\([0-9]*\)$/\1 \2/p')
tap() { adb shell input tap $((W * $1 / 1000)) $((H * $2 / 1000)); }
open_app() { adb shell am start -W -n $APP/.MainActivity; }
# Sekin emulyatorda tizimning "javob bermayapti" oynasi chiqsa, "Wait" bosiladi.
calm() {
  for _ in 1 2 3; do
    adb shell dumpsys window windows | grep -q 'Application Not Responding' || return 0
    tap 500 546
    sleep 3
  done
}

adb shell settings put global hide_error_dialogs 1
adb install -r -g apk/app-debug.apk || fail install
adb install -r -g apk/app-debug-androidTest.apk || fail install-test
open_app
sleep 8
calm
shot home
adb shell pidof $APP > /dev/null || fail launch
tap 500 885
sleep 7
shot guide
adb shell input keyevent 4
adb shell appops set $APP PROJECT_MEDIA allow
adb logcat -c
timeout 420 adb shell am instrument -w $APP.test/androidx.test.runner.AndroidJUnitRunner | tee log/instrument.txt
grep -q '^OK (' log/instrument.txt || fail end-to-end

# Test tugagach Android ilovani majburan to'xtatadi va xizmatini o'chiradi.
# Foydalanuvchi kabi: ilova ochiladi, keyin xizmat qayta yoqiladi. Bir xil qiymat yozilsa, tizim sezmaydi.
sleep 3
open_app
adb shell settings delete secure enabled_accessibility_services
adb shell settings put secure accessibility_enabled 0
sleep 3
adb shell settings put secure enabled_accessibility_services $APP/$APP.host.TouchService
adb shell settings put secure accessibility_enabled 1
wait_server || fail service-before-reboot
sleep 5
adb reboot
sleep 10
adb wait-for-device
for _ in $(seq 1 90); do
  [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
  sleep 2
done
adb shell input keyevent 82
# Ilova ochilmaydi: reboot'dan keyin server o'zi yonishi shart.
wait_server || fail reboot
open_app
sleep 12
calm
shot dashboard
tap 500 885
sleep 5
shot qr
adb shell input keyevent 4
sleep 2
# Telefon o'zini o'zi ko'radi: to'liq ekran va suzuvchi doira ko'rinishi uchun.
tap 130 330
sleep 10
shot remote
tap 906 605
sleep 3
shot tools
adb shell pidof $APP > /dev/null || fail launch-after-reboot
echo OK | tee log/result.txt
