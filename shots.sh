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
adb shell input tap 234 650; sleep 22; shot located
adb shell input tap 400 807; sleep 1; adb shell input text Cairo; sleep 1; adb shell input keyevent BACK; sleep 1; adb shell input tap 915 807; sleep 12; shot city
adb shell input tap 300 960; sleep 2; shot cairo
adb shell am force-stop $P
F=/data/data/$P/shared_prefs/${P}_preferences.xml; adb shell cat $F | grep -iE "prayer"
adb shell "grep -v 'riwaq_prayer_place\|riwaq_prayer_method\|riwaq_azkar_rem' $F | sed 's#</map>#<string name=\"riwaq_prayer_place\">52.52,13.405,Berlin</string><boolean name=\"riwaq_azkar_reminders\" value=\"true\" /></map>#' > /data/local/tmp/p.xml; cat /data/local/tmp/p.xml > $F"
go home
at(){ adb shell cmd alarm set-time $(( $(TZ=Europe/Berlin date -d "$1" +%s) * 1000 )); }
adb shell input keyevent HOME; at '2027-01-03 12:11:30'; sleep 50; adb shell date; adb shell cmd statusbar expand-notifications; sleep 3; shot prayer; adb shell cmd statusbar collapse
at '2027-01-03 14:18:30'; sleep 50; adb shell date; adb shell cmd statusbar expand-notifications; sleep 3; shot azkar
adb shell input tap 540 480; sleep 6; shot opened
adb shell dumpsys alarm | grep -A3 "app.riwaq.PRAYER" | head -6
adb reboot; sleep 20; adb wait-for-device; for i in $(seq 40); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] && break; sleep 4; done; sleep 40
echo AFTERBOOT; adb shell dumpsys alarm | grep -A3 "app.riwaq.PRAYER" | head -6
adb logcat -d | grep -E "FATAL|E AndroidRuntime" -A8 | head -40
