set -x
P=md.serghei.tripdiary; OUT=/tmp/shots; mkdir -p $OUT
sudo apt-get install -y imagemagick >/dev/null 2>&1
adb root; sleep 5; adb wait-for-device
adb install -g app/build/outputs/apk/debug/app-debug.apk
adb shell settings put global window_animation_scale 0; adb shell settings put global animator_duration_scale 0; adb shell settings put global transition_animation_scale 0
adb shell settings put global hide_error_dialogs 1
adb emu geo fix 28.857 47.2
adb shell am start -n $P/.MainActivity; sleep 12; adb shell am force-stop $P
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r')
D=/data/data/$P
put() { printf '<?xml version="1.0" encoding="utf-8"?>\n<map>%s</map>' "$2" > /tmp/x.xml; adb push /tmp/x.xml $D/shared_prefs/$1.xml; adb shell "chown $U:$U $D/shared_prefs/$1.xml; chmod 660 $D/shared_prefs/$1.xml"; }
put hero '<string name="name">Герой</string><string name="avatar">🧝</string>'
put update '<boolean name="auto" value="false" />'
put tour '<boolean name="offered" value="true" />'
put night '<string name="mode">DAY</string>'
put lang '<string name="lang">ru</string>'
python3 tools/look/seed.py > /tmp/seed.sql; adb push /tmp/seed.sql /data/local/tmp/seed.sql
adb shell "sqlite3 $D/databases/diary.db < /data/local/tmp/seed.sql; chown -R $U:$U $D/databases; restorecon -R $D"
shot() { adb exec-out screencap -p > $OUT/$1.png; }
tapt() { # tap the first node whose text contains $1 (nth = $2)
  local k; for k in 1 2 3 4 5 6; do
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml /tmp/u.xml >/dev/null
  python3 - "$1" "${2:-0}" > /tmp/xy <<'PY'
import sys,re,html
s=open('/tmp/u.xml',encoding='utf-8').read(); r=[]
for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s):
    if sys.argv[1] in html.unescape(m[1]): r.append(((int(m[2])+int(m[4]))//2,(int(m[3])+int(m[5]))//2))
print(*(r[int(sys.argv[2])] if r else (0,0)))
PY
  [ "$(cat /tmp/xy)" != "0 0" ] && [ -s /tmp/xy ] && break; sleep 3; done
  echo "tap $1 at $(cat /tmp/xy)"; adb shell input tap $(cat /tmp/xy); sleep 2; }
run() { adb shell am start -n $P/.MainActivity; sleep 8; }
prefs() { adb shell cat $D/shared_prefs/*.xml | grep -iE "map_" ; }
run; tapt "Ещё"; tapt "Карты без интернета"; shot 01-plain
tapt "Походная"; shot 02-hiking; tapt "Вся Европа"; adb shell input swipe 500 1800 500 900 300; sleep 1; shot 03-all
# "Andorra" is the smallest hiking map: press the button in its row
tapt "Андорра"; Y=$(cut -d' ' -f2 /tmp/xy); adb shell input tap 930 $Y; sleep 2; shot 04-started
adb shell svc wifi disable; adb shell svc data disable; sleep 6; shot 05-offline; adb shell svc wifi enable; adb shell svc data enable
for i in $(seq 1 45); do adb shell ls $D/files/maps/hiking | grep -q 'Andorra.map$' && break; sleep 2; done; sleep 2; shot 06-done
adb shell ls -lR $D/files/maps | grep -v svg | head -20
adb shell am force-stop $P; adb emu geo fix 1.55 42.56
adb shell "grep -l map_base $D/shared_prefs/*.xml; ls $D/shared_prefs"
run; tapt "🗺"; tapt "Походная"; shot 07-sheet; adb shell input keyevent 4; sleep 1; tapt "◎"; sleep 20; shot 08-map; adb shell input swipe 500 1400 500 1000 400; sleep 12; shot 09-map
adb shell dumpsys activity services $P | grep -c MapDownloadService
adb logcat -d | grep -iE "Rucksaga|mapsforge" | head -20
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -60
set +x
for f in $OUT/*.png; do n=$(basename $f .png); convert $f -resize 540x -quality 72 /tmp/$n.jpg; echo "@@BEGIN $n"; base64 -w 3000 /tmp/$n.jpg; echo "@@END"; done
