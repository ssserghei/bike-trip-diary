set -x
P=md.serghei.tripdiary; OUT=/tmp/shots; mkdir -p $OUT
sudo apt-get install -y imagemagick >/dev/null 2>&1
adb root; sleep 5; adb wait-for-device
adb install -g app/build/outputs/apk/debug/app-debug.apk
adb shell settings put global window_animation_scale 0; adb shell settings put global animator_duration_scale 0; adb shell settings put global transition_animation_scale 0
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
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml /tmp/u.xml >/dev/null
  python3 - "$1" "${2:-0}" > /tmp/xy <<'PY'
import sys,re,html
s=open('/tmp/u.xml',encoding='utf-8').read(); r=[]
for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s):
    if sys.argv[1] in html.unescape(m[1]): r.append(((int(m[2])+int(m[4]))//2,(int(m[3])+int(m[5]))//2))
print(*(r[int(sys.argv[2])] if r else (0,0)))
PY
  echo "tap $1 at $(cat /tmp/xy)"; adb shell input tap $(cat /tmp/xy); sleep 2; }
run() { adb shell am start -n $P/.MainActivity; sleep 8; }
run; sleep 6; shot 01-map; tapt "🗺"; sleep 4; shot 02-view; tapt "Скорость"; sleep 1; adb shell input tap 500 200; sleep 2; shot 02b
adb shell am start -n $P/.MainActivity; sleep 3
tapt "⏺"; tapt "Записать"; sleep 2; tapt "▲"
for i in $(seq 1 15); do adb emu geo fix 28.857 $(python3 -c "print(47.2+$i*0.00005)"); sleep 1; done; shot 03-rec
tapt "Рюкзак"; sleep 2; shot 04-bag; tapt "Дела"; tapt "▾" 3; shot 05-bag-open; tapt "Действия"; shot 06-actions; adb shell input keyevent 4; sleep 1
tapt "🔪"; adb shell input keyevent 4; sleep 1
XY=$(cat /tmp/xy); (adb shell "input motionevent DOWN $XY; sleep 1; input motionevent MOVE 300 900; sleep 0.3; input motionevent MOVE 300 860; sleep 2; input motionevent UP 300 860") & sleep 2.2; shot 07-drag; wait; sleep 1
tapt "Дневник"; shot 08-diary; tapt "Впереди"; sleep 3; shot 09-ahead
tapt "Ещё"; shot 10-more; tapt "Маршруты"; shot 11-tracks; adb shell input keyevent 4; sleep 1; tapt "Отряд"; shot 12-party
put night '<string name="mode">NIGHT</string>'; put lang '<string name="lang">ro</string>'
adb shell am force-stop $P; put night '<string name="mode">NIGHT</string>'; put lang '<string name="lang">ro</string>'; adb shell wm size 1080x2100; adb shell wm density 480
run; shot 13-map-ro; tapt "Rucsac"; shot 14-bag-ro; tapt "⚙️"; shot 15-more-ro; tapt "🧭"; sleep 2; shot 16-ahead-ro
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -60
set +x
for f in $OUT/*.png; do n=$(basename $f .png); convert $f -resize 540x -quality 72 /tmp/$n.jpg; echo "@@BEGIN $n"; base64 -w 3000 /tmp/$n.jpg; echo "@@END"; done
