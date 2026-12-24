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
put settings '<string name="class">HIKER</string><string name="layouts_HIKER">HIKER&#9;ОсновнаяПВД</string>'
# The database as build 65 left it: the new build has to upgrade it on its first start
python3 tools/look/seed.py > /tmp/seed.sql; adb push /tmp/seed.sql /data/local/tmp/seed.sql
adb shell "rm -f $D/databases/diary.db*; sqlite3 $D/databases/diary.db < /data/local/tmp/seed.sql; chown -R $U:$U $D/databases; restorecon -R $D"
shot() { adb exec-out screencap -p > $OUT/$1.png; }
find() { # centre of the nth node whose text contains $1 → /tmp/xy ("0 0" when there is none)
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml /tmp/u.xml >/dev/null
  python3 - "$1" "${2:-0}" > /tmp/xy <<'PY'
import sys,re,html
s=open('/tmp/u.xml',encoding='utf-8').read(); r=[]
for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s):
    if sys.argv[1] in html.unescape(m[1]): r.append(((int(m[2])+int(m[4]))//2,(int(m[3])+int(m[5]))//2))
n=int(sys.argv[2])
print(*(r[n] if len(r)>n else (0,0)))
PY
}
tapt() { find "$1" "${2:-0}"; echo "tap $1 at $(cat /tmp/xy)"; [ "$(cat /tmp/xy)" != "0 0" ] && adb shell input tap $(cat /tmp/xy); sleep 2; }
seek() { # the nth slider on the screen: x1 x2 y → /tmp/sk
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml /tmp/u.xml >/dev/null
  python3 - "${1:-0}" > /tmp/sk <<'PY'
import sys,re
s=open('/tmp/u.xml',encoding='utf-8').read()
r=[m for m in re.finditer(r'<node [^>]*?class="android.widget.SeekBar"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s)]
n=int(sys.argv[1])
if len(r)>n:
    m=r[n]; print(int(m[1]),int(m[3]),(int(m[2])+int(m[4]))//2)
else: print(0,0,0)
PY
}
slide() { # moves the nth slider from $2 to $3 (parts of its length, 0..1)
  seek "$1"; read A B Y < /tmp/sk; echo "slider $1: $A $B $Y"
  [ "$Y" != "0" ] && adb shell input swipe $(python3 -c "print(int($A+($B-$A)*$2), $Y, int($A+($B-$A)*$3), $Y)") 600; sleep 2; }
drag() { # holds the cell named $1, carries it to the node named $2 (nth $3, shifted by $4 px) and lets go; $5 = a shot while held
  find "$1"; read X Y < /tmp/xy
  adb shell input motionevent DOWN $X $Y; sleep 1.3
  adb shell input motionevent MOVE $X $((Y-30)); sleep 0.3; adb shell input motionevent MOVE $X $((Y-60)); sleep 0.5
  find "$2" "${3:-0}"; read TX TY < /tmp/xy; TX=$((TX+${4:-0})); echo "drag $1 ($X $Y) to $2 ($TX $TY)"
  adb shell input motionevent MOVE $(((X+TX)/2)) $(((Y+TY)/2)); sleep 0.3
  adb shell input motionevent MOVE $TX $((TY+6)); sleep 0.3; adb shell input motionevent MOVE $TX $TY; sleep 0.8
  [ -n "$5" ] && shot "$5"
  adb shell input motionevent UP $TX $TY; sleep 2; }
run() { adb shell am start -n $P/.MainActivity; sleep 8; }

run; sleep 6; shot 01-map
tapt "Рюкзак"; sleep 3; shot 02-bag
# The card of a thing: slider, quick helpings, undo
tapt "Печенье"; sleep 1; shot 03-card
tapt "Съел 1"; sleep 1; shot 04-ate-toast
tapt "Отменить"; sleep 2; shot 05-undone
tapt "Печенье"; sleep 1; slide 0 0.66 0.3; shot 06-card-slid; adb shell input keyevent 4; sleep 1
tapt "Кофе"; sleep 1; shot 07-card-coffee; adb shell input keyevent 4; sleep 1
tapt "Нож"; sleep 1; shot 08-card-gear; adb shell input keyevent 4; sleep 1
# Dragging: onto an action, onto the bin when nothing is left, next to another thing
drag "Орехи" "Съесть" 0 0 09-drag-zones; shot 10-ate-by-drag
drag "Чай" "Выбросить"; shot 11-ended-removed
drag "Трусы" "Выбросить"; shot 12-ghost-removed
drag "Нож" "Горелка" 0 40 13-drag-reorder; shot 14-reordered
adb shell input swipe 540 1700 540 900 400; sleep 1; shot 15-bag-lower
tapt "＋"; sleep 1; shot 16-plus-sheet; tapt "Из готового набора"; sleep 3; shot 17-kit
tapt "Готово"; sleep 1
tapt "ОсновнаяПВД"; sleep 1; shot 18-layout-menu; tapt "Переименовать"; sleep 1; shot 19-rename; tapt "Отмена"
tapt "ОсновнаяПВД"; sleep 1; tapt "Новая раскладка"; sleep 1; shot 20-new-layout; tapt "Отмена"
tapt "Действия"; sleep 1; shot 21-actions; adb shell input keyevent 4; sleep 1
# The map: one-touch sip, the stop
tapt "Карта"; sleep 3; tapt "Глоток"; sleep 1; shot 22-sip
tapt "Привал"; sleep 2; shot 23-rest; slide 0 1.0 0.4; slide 1 1.0 0.5; shot 24-rest-moved; tapt "Готово"; sleep 1; shot 25-rest-done
sleep 8; tapt "Рюкзак"; sleep 2; shot 26-bag-after
put night '<string name="mode">NIGHT</string>'; put lang '<string name="lang">ro</string>'
adb shell am force-stop $P; put night '<string name="mode">NIGHT</string>'; put lang '<string name="lang">ro</string>'; adb shell wm size 1080x2100; adb shell wm density 480
run; shot 27-map-ro; tapt "Rucsac"; sleep 2; shot 28-bag-ro
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -80
set +x
for f in $OUT/*.png; do n=$(basename $f .png); convert $f -resize 540x -quality 72 /tmp/$n.jpg; echo "@@BEGIN $n"; base64 -w 3000 /tmp/$n.jpg; echo "@@END"; done
