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
W=12 go empty
go settings --es page prayer
adb shell input tap 300 480; sleep 20; shot located
adb shell input tap 400 640; adb shell input text Cairo; adb shell input keyevent BACK; sleep 1; adb shell input tap 950 640; sleep 8; shot city
# the same place in every run, without depending on the location service
adb shell am force-stop $P
F=/data/data/$P/shared_prefs/${P}_preferences.xml; adb shell cat $F | grep -i prayer
adb shell "grep -v 'riwaq_prayer_place' $F | sed 's#</map>#<string name=\"riwaq_prayer_place\">52.52,13.405,Berlin</string></map>#' > /data/local/tmp/p.xml; cat /data/local/tmp/p.xml > $F"
go home; go azkar --es page azkar; go morning --es chapter morning
adb shell input tap 500 900; sleep 2; shot counted
go tasbih --es page tasbih; for i in 1 2 3; do adb shell input tap 540 1150; done; sleep 1; shot tasbih2
go qibla --es page qibla; go calendar --es page calendar; go names --es page names; go zakat --es page zakat
go home2
adb shell dumpsys alarm | grep -A4 "app.riwaq.PRAYER" | head -12
T=$(adb shell dumpsys alarm | grep -B3 -A6 "app.riwaq.PRAYER" | grep -oE "origWhen[ =][0-9: .-]+" | head -1); echo "WHEN $T"
# jump to just before Dhuhr of 3 January 2027, 12:11
adb shell cmd alarm set-time $(( $(TZ=Europe/Berlin date -d '2027-01-03 12:10:30' +%s) * 1000 )); adb shell input keyevent HOME; sleep 50; adb shell date; adb shell cmd statusbar expand-notifications; sleep 3; shot notification
adb shell cmd statusbar collapse; adb shell dumpsys alarm | grep -A3 "app.riwaq.PRAYER" | head -6
adb shell cmd locale set-app-locales $P --locales ar; sleep 2; go arhome; go arcal --es page calendar; go arset --es page prayer
adb logcat -d | grep -E "FATAL|E AndroidRuntime" -A8 | head -40
