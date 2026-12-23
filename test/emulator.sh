#!/bin/bash
# Emulyatorda Lahzam APK testi: ochilishi, sayt, kamera/mikrofon ruxsat oynasi, galereyaga saqlash
APK="$1"
OUT=shots
mkdir -p $OUT
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
allow() {
  for i in 1 2 3; do
    sleep 3
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    adb pull /sdcard/ui.xml "$OUT/ui-$1-$i.xml" >/dev/null 2>&1
    XY=$(python3 test/tap.py "$OUT/ui-$1-$i.xml")
    if [ -n "$XY" ]; then
      shot "perm-$1-$i"
      echo "tap $XY" >> $OUT/log.txt
      adb shell input tap $XY
    fi
  done
}
adb logcat -c
adb install -r "$APK" | tee $OUT/log.txt
adb shell am start -n uz.lahzam.app/.MainActivity
sleep 25
shot 1-ochildi
PID=$(adb shell pidof uz.lahzam.app | tr -d '\r')
echo "pid=$PID" >> $OUT/log.txt
adb forward tcp:9222 localabstract:webview_devtools_remote_$PID
curl -s 127.0.0.1:9222/json > $OUT/targets.json
node test/cdp.mjs check > $OUT/check.json; cat $OUT/check.json
node test/cdp.mjs devices > $OUT/devices.json
( node test/cdp.mjs video > $OUT/video.json ) &
allow video
wait
cat $OUT/video.json
( node test/cdp.mjs audio > $OUT/audio.json ) &
allow audio
wait
cat $OUT/audio.json
node test/cdp.mjs front > $OUT/front.json; cat $OUT/front.json
node test/cdp.mjs devices > $OUT/devices2.json; cat $OUT/devices2.json
node test/cdp.mjs save > $OUT/save.json; cat $OUT/save.json
sleep 4
shot 2-saqlandi
adb shell content query --uri content://media/external/images/media --projection _display_name:relative_path > $OUT/gallery.txt 2>&1; adb shell ls -la /sdcard/Pictures/Lahzam/ >> $OUT/gallery.txt 2>&1; cat $OUT/gallery.txt
adb shell dumpsys package uz.lahzam.app | grep -E "CAMERA|RECORD_AUDIO" > $OUT/perms.txt; cat $OUT/perms.txt
shot 3-oxiri
node test/cdp.mjs google > $OUT/google.json; cat $OUT/google.json
sleep 10
shot 4-google
node test/cdp.mjs page > $OUT/google-page.json; cat $OUT/google-page.json
adb logcat -d | grep -iE "lahzam|AndroidRuntime|FATAL|chromium" | tail -400 > $OUT/logcat.txt
adb forward --remove-all || true
exit 0
