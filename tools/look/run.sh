set -x
P=md.serghei.tripdiary; OUT=/tmp/shots; mkdir -p $OUT
sudo apt-get install -y imagemagick >/dev/null 2>&1
adb root; sleep 5; adb wait-for-device
adb install -g app/build/outputs/apk/debug/app-debug.apk
adb shell settings put global window_animation_scale 0; adb shell settings put global animator_duration_scale 0; adb shell settings put global transition_animation_scale 0
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell settings put global hide_error_dialogs 1   # «Pixel Launcher isn't responding» must not cover the app
adb emu geo fix 28.857 47.2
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
put settings '<string name="class">HIKER</string><string name="layouts_HIKER">HIKER&#9;ОсновнаяПВД</string>'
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
    adb emu geo fix 28.857 47.2 >/dev/null
    adb shell dumpsys location 2>/dev/null | grep -q "Location\[gps" && { echo "gps: a fix after $k"; return 0; }
    sleep 2
  done; echo "gps: no fix"; adb shell dumpsys location | grep -iE "Location\[|enabled" | head -6; }
buttons() { has "◎" || { adb shell input tap 300 600; sleep 2; }; }   # the map with its buttons, not the clean one

# ---------- the map: no «Глоток»; a strap that is silent gives its row to what the bag holds
adb shell cmd location set-location-enabled true
run; gps; sleep 4; shot 01-map
tapt "◎"; sleep 5; shot 02-follow-on
has "Привал" || { echo "the map is not ready yet"; sleep 5; buttons; gps; tapt "◎"; sleep 6; shot 02-follow-on; }
adb shell input swipe 540 1250 300 1550 500; sleep 2; shot 03-follow-off
sleep 8   # the hint about «◎» leaves the top of the screen
tapt "▴"; sleep 1; shot 04-strip-folded; tapt "▾"; sleep 1
tapt "≈"; sleep 3; shot 05-bag-from-strip
# ---------- the bag: a pie without calories is counted by a guess
tapt "Пирожок"; sleep 1; shot 06-card-pie
tapt "Съел 1"; sleep 1; shot 07-ate-pie; sleep 9
tapt "＋"; sleep 1; tapt "Новая вещь"; sleep 2; tapt "Название"; sleep 2; adb shell input text "Lavash"; sleep 2; hidekb; sleep 1; shot 08-new-thing-guess
tapt "Отмена"; sleep 1
# ---------- the diary: guessed numbers are marked, the old pies and the soup got theirs
tapt "Дневник"; sleep 3; shot 09-diary
tapt "Суп в столовой"; sleep 2; shot 10-entry-guess; back; sleep 1
tapt "Карта"; sleep 3; buttons; shot 11-map-after-pie
# ---------- a stop: the usual sip lives here now; a snack past the bag has two sources
tapt "Привал"; sleep 2; shot 12-rest
tapt "Привычный глоток"; sleep 1; shot 14-sip-size; tapt "Отмена"; sleep 1
tapt "Съел не из рюкзака"; sleep 2; shot 15-snack
tapt "Что съел или выпил"; sleep 2; adb shell input text "Burger"; sleep 2; hidekb; sleep 1; shot 16-snack-guess
tapt "Бесплатно"; sleep 1; shot 17-snack-free
tapt "Записать"; sleep 2; shot 18-snack-saved; sleep 9
closeif "Сдвинь ползунок"
# ---------- recording: no «За мной», «◎» is yellow while the map follows, a drag lets it go
buttons
tapt "⏺"; sleep 1; tapt "Записать трек"; sleep 5; shot 19-recording
adb shell input swipe 540 1400 300 1650 500; sleep 2; shot 20-recording-dragged
tapt "Стоп"; tapt "Закончить" 1; sleep 2; shot 21-stopped
find "▲"; [ "$(cat /tmp/xy)" != "0 0" ] && adb shell input tap $(cat /tmp/xy); sleep 1
# ---------- the strap's settings keep a way to the pulse limits
tapt "Ещё"; sleep 2; tapt "Датчик пульса"; sleep 2; shot 22-sensor
tapt "Пороги пульса"; sleep 1; shot 23-limits; tapt "Отмена"; sleep 1
# ---------- an empty layout: nothing to tell about, the strip is as it was for people without a strap
tapt "Рюкзак"; sleep 3
tapt "ОсновнаяПВД"; sleep 1; tapt "Новая раскладка"; sleep 1; tapt "Лёгкий"; tapt "Создать"; sleep 2; shot 24-empty-layout
tapt "Карта"; sleep 3; buttons; shot 25-map-empty-bag
tapt "Рюкзак"; sleep 3; tapt "Лёгкий"; sleep 1; tapt "ОсновнаяПВД"; sleep 2
# ---------- another language and the night
adb shell am force-stop $P; put night '<string name="mode">NIGHT</string>'; put lang '<string name="lang">ro</string>'
run; sleep 4; buttons; shot 26-map-ro
tapt "Popas"; sleep 2; tapt "Mâncat nu"; sleep 2; shot 27-snack-ro
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -80
set +x
for f in $OUT/*.png; do n=$(basename $f .png); convert $f -resize 540x -quality 70 /tmp/$n.jpg; echo "@@BEGIN $n"; base64 -w 3000 /tmp/$n.jpg; echo "@@END"; done
