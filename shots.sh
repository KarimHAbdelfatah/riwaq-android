set -x
adb shell settings put global hide_error_dialogs 1
adb install -r $(ls app/build/outputs/apk/debug/*.apk | grep -E 'x86_64|universal' | head -1)
adb root; sleep 5; adb wait-for-device
P=$(adb shell pm list packages | tr -d '\r' | sed 's/package://' | grep '^app.riwaq' | head -1)
A=$P/eu.kanade.tachiyomi.ui.islam.IslamActivity
adb shell am force-stop com.google.android.apps.nexuslauncher
adb shell cmd alarm set-timezone Europe/Berlin; adb shell settings put global auto_time 0
shot(){ adb exec-out screencap -p > s.png; convert s.png -resize ${2:-420} -quality 62 s.jpg; echo "SHOT $1 $(base64 -w0 s.jpg)"; }
go(){ adb shell am force-stop $P; adb shell am start -W -n $A "${@:2}"; sleep ${W:-5}; shot $1; }
adb shell pm grant $P android.permission.ACCESS_COARSE_LOCATION; adb shell pm grant $P android.permission.ACCESS_FINE_LOCATION 2>/dev/null; adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb emu geo fix 13.405 52.52
W=12 go settings --es page prayer
adb shell input tap 400 807; sleep 1; adb shell input text Berl; sleep 1; adb shell input keyevent BACK; sleep 1; adb shell input tap 915 807; sleep 6; shot city
adb shell input tap 300 920; sleep 3; shot chosen
adb shell input keyevent BACK; sleep 3; shot home
M=$P/eu.kanade.tachiyomi.ui.main.MainActivity; adb shell am start -W -n $M; sleep 12; shot main
adb logcat -d | grep -E "FATAL|E AndroidRuntime" -A8 | head -40
