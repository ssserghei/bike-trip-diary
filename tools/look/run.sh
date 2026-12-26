set -x
P=md.serghei.tripdiary; OUT=/tmp/shots; mkdir -p $OUT
sudo apt-get install -y imagemagick python3-pil >/dev/null 2>&1
adb root; sleep 5; adb wait-for-device
adb install -g app/build/outputs/apk/debug/app-debug.apk
adb shell settings put global window_animation_scale 0; adb shell settings put global animator_duration_scale 0; adb shell settings put global transition_animation_scale 0
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell settings put global hide_error_dialogs 1   # «Pixel Launcher isn't responding» must not cover the app
adb emu geo fix 25.36 47.345
adb shell input keyevent 82; sleep 15   # the launcher finishes its own start first
adb shell am start -n $P/.MainActivity; sleep 12; adb shell am force-stop $P
U=$(adb shell stat -c %u /data/data/$P | tr -d '\r')
D=/data/data/$P
putf() { adb push "$2" $D/shared_prefs/$1.xml; adb shell "chown $U:$U $D/shared_prefs/$1.xml; chmod 660 $D/shared_prefs/$1.xml"; }
put() { printf '<?xml version="1.0" encoding="utf-8"?>\n<map>%s</map>' "$2" > /tmp/x.xml; putf "$1" /tmp/x.xml; }
put hero '<string name="name">Герой</string><string name="avatar">🧝</string>'
put update '<boolean name="auto" value="false" />'
put tour '<boolean name="offered" value="true" />'
put night '<string name="mode">DAY</string>'
put lang '<string name="lang">ru</string>'
put settings '<string name="class">HIKER</string><string name="layouts_HIKER">HIKER&#9;ОсновнаяПВД</string><boolean name="map_beasts" value="false" />'
put sensors '<string name="hr_address">AA:BB:CC:DD:EE:FF</string><string name="hr_name">Coospo H6</string>'
python3 tools/look/seed.py party > /tmp/party.xml; putf party /tmp/party.xml
python3 tools/look/seed.py squad > /tmp/squad.xml; putf squad /tmp/squad.xml
# The database as build 65 left it, with food eaten without calories: the new build has to upgrade it on its first start
python3 tools/look/seed.py > /tmp/seed.sql; adb push /tmp/seed.sql /data/local/tmp/seed.sql
adb shell "rm -f $D/databases/diary.db*; sqlite3 $D/databases/diary.db < /data/local/tmp/seed.sql; chown -R $U:$U $D/databases; restorecon -R $D"
shot() { adb exec-out screencap -p > $OUT/$1.png; }
dump() { # the screen as uiautomator sees it → /tmp/u.xml; a busy screen is asked again
  for k in 1 2 3 4; do
    adb shell rm -f /sdcard/u.xml; adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
    if adb pull /sdcard/u.xml /tmp/u.xml >/dev/null 2>&1; then
      # A system window «… isn't responding» lies over the app: «Wait», and look again
      grep -q "responding" /tmp/u.xml || return 0
      W=$(python3 -c "
import re
s=open('/tmp/u.xml',encoding='utf-8').read()
m=re.search(r'text=\"Wait\"[^>]*?bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',s)
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else print(540,1240)")
      echo "system dialog: Wait at $W"; adb shell input tap $W; sleep 2
    else sleep 1; fi
  done; echo '<hierarchy/>' > /tmp/u.xml; }
find() { # centre of the nth node whose text contains $1 → /tmp/xy ("0 0" when there is none)
  dump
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
back() { adb shell input keyevent 4; sleep 1; }
has() { find "$1"; [ "$(cat /tmp/xy)" != "0 0" ]; }
closeif() { has "$1" && back; }                       # Back only when a sheet with this text is open
hidekb() { adb shell dumpsys input_method | grep -q "mInputShown=true" && back; }
seek() { # the nth slider on the screen: x1 x2 y → /tmp/sk
  dump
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
  [ "$X $Y" = "0 0" ] && { echo "drag: no $1"; return; }
  adb shell input motionevent DOWN $X $Y; sleep 1.3
  adb shell input motionevent MOVE $X $((Y-30)); sleep 0.3; adb shell input motionevent MOVE $X $((Y-60)); sleep 0.5
  find "$2" "${3:-0}"; read TX TY < /tmp/xy; TX=$((TX+${4:-0})); echo "drag $1 ($X $Y) to $2 ($TX $TY)"
  [ "$TX $TY" = "${4:-0} 0" ] && { echo "drag: no $2"; adb shell input motionevent UP $X $((Y-60)); return; }
  adb shell input motionevent MOVE $(((X+TX)/2)) $(((Y+TY)/2)); sleep 0.3
  adb shell input motionevent MOVE $TX $((TY+6)); sleep 0.3; adb shell input motionevent MOVE $TX $TY; sleep 0.8
  [ -n "$5" ] && shot "$5"
  adb shell input motionevent UP $TX $TY; sleep 2; }
run() { adb shell am start -n $P/.MainActivity; sleep 8; }

gps() { # the emulator's GPS has to tell its place before «◎» can take the map there
  for k in $(seq 1 12); do
    adb emu geo fix 25.36 47.345 >/dev/null
    adb shell dumpsys location 2>/dev/null | grep -q "Location\[gps" && { echo "gps: a fix after $k"; return 0; }
    sleep 2
  done; echo "gps: no fix"; adb shell dumpsys location | grep -iE "Location\[|enabled" | head -6; }
buttons() { has "◎" || { adb shell input tap 300 600; sleep 2; }; }   # the map with its buttons, not the clean one

if [ "$PART" = long ]; then
mkdir -p /tmp/poi; curl -sSf -o /tmp/r.zip https://ftp.gwdg.de/pub/misc/openstreetmap/openandromaps/pois/mapsforge/europe/Romania.Poi.zip || curl -sSf -o /tmp/r.zip https://osm.mathematik.tu-darmstadt.de/pub/openstreetmap/openandromaps/pois/mapsforge/europe/Romania.Poi.zip
unzip -oq /tmp/r.zip -d /tmp/poi; python3 tools/look/prep.py in
java -cp app/build/tmp/kotlin-classes/debug:$(command find ~/.gradle -name 'kotlin-stdlib-2*.jar' | head -1) tools/look/Read.java; python3 tools/look/prep.py out
adb shell cmd location set-location-enabled true
python3 tools/look/prep.py route > /tmp/route.sql; adb push /tmp/route.sql /data/local/tmp/route.sql
adb shell "sqlite3 $D/databases/diary.db < /data/local/tmp/route.sql; chown -R $U:$U $D/databases"
FD=$D/files/maps/hiking
adb shell "mkdir -p $FD"; adb push /tmp/Romania.find $FD/Romania.find; adb shell "chown -R $U:$U $D/files; restorecon -R $D/files $D/databases; ls -la $FD"
wait_find() { S=$(date +%s); for k in $(seq 1 60); do has "Ищу…" || break; sleep 2; done; echo "tap-time $1: $(( $(date +%s) - S )) s"; }
run; sleep 12; tapt "Впереди"; sleep 6; shot 01-ahead
tapt "🔎"; sleep 2; shot 02-sheet
for k in "Кемпинги" "Отели и гостевые дома" "Приюты в горах"; do tapt "$k"; done
tapt "Найти и поставить"; shot 03-busy; wait_find offline; sleep 1; shot 04-found
sleep 9; shot 05-ahead
tapt "Карта"; sleep 8; shot 07-map; adb shell dumpsys gfxinfo $P reset >/dev/null
adb shell input swipe 300 1300 700 1100 500; adb shell input swipe 700 1100 300 1300 500; sleep 3; shot 08-map-moved
adb shell dumpsys gfxinfo $P | grep -E "Total frames|Janky|90th|99th"
tapt "📍"; sleep 2; tapt "🚰 Вода"; sleep 4; shot 08b-water; tapt "🛒 Еда"; sleep 4; shot 08c-food; tapt "🗂 Все"; back
tapt "Впереди"; sleep 6; tapt "🔎"; sleep 2; shot 09-counts
adb shell input swipe 540 1700 540 900 400; sleep 1; tapt "Убрать все"; sleep 4; shot 10-removed
adb shell am force-stop $P; adb shell rm $FD/Romania.find
run; sleep 6; tapt "Впереди"; sleep 6; tapt "🔎"; sleep 2
tapt "Найти и поставить"; wait_find online; shot 11-online; sleep 8
else
cat > /tmp/mark.py <<'PY'
# centre of the nth round mark of a colour on the screenshot: mark.py file RRGGBB n
import sys
from PIL import Image
im=Image.open(sys.argv[1]).convert('RGB'); c=tuple(int(sys.argv[2][k:k+2],16) for k in (0,2,4)); n=int(sys.argv[3])
g={}
for y in range(420,1500,3):
    for x in range(20,880,3):
        p=im.getpixel((x,y))
        if all(abs(a-b)<14 for a,b in zip(p,c)): g.setdefault((x//80,y//80),[]).append((x,y))
r=sorted(g.values(),key=len,reverse=True)
r=[(sum(a for a,_ in v)//len(v),sum(b for _,b in v)//len(v)) for v in r if len(v)>25]
print(*(r[n] if len(r)>n else (0,0)))
PY
mark() { shot tmpm; XY=$(python3 /tmp/mark.py $OUT/tmpm.png $1 ${2:-0}); rm -f $OUT/tmpm.png; echo "tap mark $1 at $XY"; [ "$XY" != "0 0" ] && adb shell input tap $XY; sleep ${3:-2}; }
FD=$D/files/maps/hiking
adb shell "mkdir -p $FD"; adb push tools/look/region.find $FD/Romania.find; adb shell "chown -R $U:$U $D/files; restorecon -R $D/files"
run; gps; sleep 6; buttons; sleep 2
adb shell am force-stop $P; run; gps; sleep 8; shot 01-map
tapt "📍"; sleep 2; shot 02-panel
tapt "Еда"; sleep 4; shot 03-food
tapt "Вода"; sleep 4; shot 04-water
tapt "📌 ▾"; shot 05-pin-menu; tapt "Закрепить все на экране"; sleep 2; shot 06-pinned
sleep 9; tapt "Еда"; sleep 3; shot 07-food-and-pinned
tapt "🗑 ▾"; shot 08-bin-menu; tapt "Убирать касанием"; sleep 1; shot 09-touch-mode
mark 5D4037 0 1; shot 10-one-removed; adb shell input tap 694 350; sleep 3; shot 11-undone
mark 5D4037 0 11; tapt "Готово"; tapt "🔎 Найти"; sleep 4; shot 12-search-again
sleep 9; tapt "🗑 ▾"; tapt "Убрать все на экране"; sleep 1; shot 13-bulk; adb shell input tap 694 350; sleep 3; shot 14-bulk-undone
adb shell input tap 450 600; sleep 2; shot 15-tap-empty
tapt "📌 ▾"; tapt "Закреплять касанием"; mark 8D6E63 0 1; shot 15b-touch-pin; tapt "Готово"
sleep 6; tapt "Ремонт"; sleep 3; tapt "Вдоль маршрута"; sleep 1; tapt "до 30"; sleep 1; tapt "до 50"; sleep 1; tapt "🔎 Найти"; sleep 5; shot 16-bike-along
sleep 8; tapt "Ближе всего"; sleep 5; shot 17-nearest; back; sleep 2; shot 17b-after-back; sleep 1
tapt "Впереди"; sleep 5; shot 18-ahead-fix
tapt "🚰 Вода"; sleep 3; shot 19-ahead-water
tapt "🔎"; sleep 2; shot 20-along-sheet; back
tapt "🗂 Все"; sleep 1; tapt "Карта"; sleep 4; tapt "🗺"; sleep 2; shot 21-view-sheet; back
# ---------- without the search file: the internet
adb shell am force-stop $P; adb shell rm $FD/Romania.find; run; sleep 5; tapt "📍" 0; sleep 1
tapt "Аптека"; sleep 2; shot 22-no-file; tapt "На экране"; tapt "🔎 Найти"; for k in 1 2 3 4 5 6 7 8 9 10 11 12; do sleep 4; has "Ищу…" || break; done; shot 23-online
adb shell svc wifi disable; adb shell svc data disable; sleep 3
sleep 8; tapt "🔎 Найти"; sleep 8; shot 24-no-net
adb shell am force-stop $P; put night '<string name="mode">NIGHT</string>'; put lang '<string name="lang">ro</string>'
run; sleep 6; tapt "💊"; sleep 2; shot 25-ro; tapt "🗑 ▾"; shot 26-ro-bin; back
tapt "În față"; sleep 4; shot 27-ahead-ro
fi
adb logcat -d | grep -E "ANR in|Skipped [0-9]{3,} frames" | tail -8
adb logcat -d -s Overpass | tail -20
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -80
set +x
for f in $OUT/*.png; do n=$(basename $f .png); convert $f -resize 810x -quality 75 /tmp/$n.jpg; echo "@@BEGIN $n"; base64 -w 3000 /tmp/$n.jpg; echo "@@END"; done
