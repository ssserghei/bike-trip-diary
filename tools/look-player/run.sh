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
adb shell mkdir -p $D/files/chat
adb push tools/look/bridge.jpg $D/files/chat/seed-photo.bin; adb push tools/look/voice.ogg $D/files/chat/seed-voice.bin
adb shell "chown -R $U:$U $D/files; restorecon -R $D"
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

up() { adb shell input swipe 540 1700 540 700 500; sleep 1; }
sudo apt-get install -y ffmpeg >/dev/null 2>&1
M=/tmp/Music; B="$M/В дебрях Уссурийского края"; A="$M/Песни у костра"; mkdir -p "$B" "$A/CD2" "$M/Пустая"
mk() { ffmpeg -loglevel error -y -f lavfi -i "sine=frequency=$2:duration=$3" -ac 1 -ar 16000 -b:a 16k "$1"; }
mk /tmp/long.mp3 330 750; mk /tmp/short.mp3 440 14
for i in 1 2 3 9 10 11; do cp /tmp/long.mp3 "$B/Глава $i.mp3"; done
for i in 1 3; do cp /tmp/short.mp3 "$A/0$i Песня.mp3"; done; head -c 20000 /dev/urandom > "$A/02 Битый файл.mp3"; cp /tmp/short.mp3 "$A/CD2/01 Ещё песня.mp3"
cp /tmp/long.mp3 "$M/Отдельная книга.mp3"; echo x > "$M/readme.txt"; mk /tmp/new.mp3 500 20
adb shell mkdir -p /sdcard/Documents/Rucksaga; adb push $M /sdcard/Documents/Rucksaga/; adb push /tmp/new.mp3 "/sdcard/Download/Новая песня.mp3"
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download >/dev/null
adb shell ls -R /sdcard/Documents/Rucksaga

adb shell cmd location set-location-enabled true
st() { echo "CHECK $1: $(adb shell dumpsys media_session | tr -d '\r' | grep -A40 "md.serghei.tripdiary" | grep -m1 -oE "state=[A-Z_]+\([0-9]\), position=[0-9]+|state=[0-9]+, position=[0-9]+") $(adb shell dumpsys media_session | tr -d '\r' | grep -A40 "md.serghei.tripdiary" | grep -m1 -oE "description=.*") fg=$(adb shell dumpsys activity services $P | grep -A25 AudioService | grep -m1 -oE "isForeground=[a-z]+")"; }
key() { adb shell cmd media_session dispatch $1; sleep 2; }
prefs() { adb shell cat $D/shared_prefs/audio.xml; }
desc() { dump; python3 - "$1" > /tmp/xy <<'PY'
import sys,re,html
s=open('/tmp/u.xml',encoding='utf-8').read()
r=[m for m in re.finditer(r'<node [^>]*?content-desc="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s) if html.unescape(m[1])==sys.argv[1]]
m=r[-1] if r else None
print((int(m[2])+int(m[4]))//2,(int(m[3])+int(m[5]))//2) if m else print(0,0)
PY
echo "press-desc $1 at $(cat /tmp/xy)"; [ "$(cat /tmp/xy)" != "0 0" ] && adb shell input tap $(cat /tmp/xy); sleep 2; }
adb shell input keyevent 126; sleep 2; st "headset, nothing played yet"
run; gps; tapt "Ещё"; shot 01-more; tapt "Музыка и аудиокниги"; sleep 2; shot 02-first
tapt "Выбрать папку"; sleep 5; shot 03-system
find "USE THIS FOLDER"; [ "$(cat /tmp/xy)" = "0 0" ] && tapt "Use this folder" || tapt "USE THIS FOLDER"
sleep 3; dump; python3 - > /tmp/xy <<'PY'
import re
s=open('/tmp/u.xml',encoding='utf-8').read()
m=re.search(r'text="(?:ALLOW|Allow)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s)
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else print(0,0)
PY
echo "allow at $(cat /tmp/xy)"; adb shell input tap $(cat /tmp/xy)
sleep 6; shot 04-list
tapt "В дебрях"; sleep 2; shot 05-book; tapt "Глава 2"; sleep 4; st "chapter 2 plays"
desc "Вперёд на 30 секунд"; desc "Вперёд на 30 секунд"; desc "Назад на 15 секунд"; st "after +30 +30 -15"
tapt "Скорость"; shot 06-speed; tapt "1.25"; sleep 1; shot 07-book-playing; st "speed 1.25"
back; sleep 1; shot 08-list-playing; back; sleep 1; tapt "Карта"; sleep 2; buttons; shot 09-map-strip
adb shell input keyevent 3; sleep 6; st "app in background"; adb shell cmd statusbar expand-notifications; sleep 3; shot 10-shade; adb shell cmd statusbar collapse
adb shell input keyevent 223; sleep 20; st "screen off 20 s"; adb shell input keyevent 224; sleep 2; shot 11-lock; adb shell input keyevent 82; adb shell wm dismiss-keyguard; sleep 1
key pause; st "headset pause"; prefs
adb shell "kill -9 \$(pidof $P)"; sleep 4; st "process killed"; key play; sleep 6; st "headset play after kill"
key next; sleep 3; st "next = chapter 3 from 0"
run; sleep 3; shot 12-strip-again
# ---------- a voice message in the chat: the player falls silent, then goes on
buttons; tapt "💬"; sleep 3; dump; python3 - > /tmp/mic <<'PY'
import re
s=open('/tmp/u.xml',encoding='utf-8').read()
r=[m for m in re.finditer(r'text="🎤"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s)]
m=r[-1] if r else None
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else print('980 2200')
PY
read X Y < /tmp/mic; adb shell input motionevent DOWN $X $Y; sleep 3; st "voice being recorded"; adb shell input motionevent UP $X $Y; sleep 3; st "voice sent"; back; back; sleep 1
# ---------- songs with a broken file, a book without a folder
run; tapt "Ещё"; tapt "Музыка и аудиокниги"; sleep 3; tapt "Песни у костра"; sleep 2; shot 13-songs; tapt "03 Песня"; sleep 20; st "song 3 ended, CD2"; sleep 12; st "album ended"
tapt "01 Песня"; sleep 18; shot 14-broken; st "over the broken file"
back; tapt "Отдельная книга"; sleep 3; for k in 1 2 3; do desc "Вперёд на 30 секунд"; done; st "single book 90 s"; prefs
tapt "В дебрях"; sleep 1; tapt "Глава 10"; sleep 3; back; sleep 2; shot 15-places; tapt "Отдельная книга"; sleep 3; st "single book again from its place"
# ---------- a folder and files from the phone
tapt "＋ Папка"; adb shell input text "Kniga"; sleep 1; shot 16-new; tapt "Создать"; sleep 3; tapt "＋ Файлы"; sleep 4; shot 17-picker
find "Новая песня"; [ "$(cat /tmp/xy)" = "0 0" ] && { desc "Show roots"; tapt "Downloads"; sleep 2; }; tapt "Новая песня"; sleep 5; shot 18-added; adb shell ls -lR /sdcard/Documents/Rucksaga/Music/Kniga
desc "Закрыть плеер"; sleep 2; shot 19-closed; st "closed"
# ---------- with a track being recorded, at night, in Romanian
back; tapt "Отдельная книга"; sleep 2; back; tapt "Карта"; sleep 1; adb shell input tap 80 322; sleep 2; shot 23-rec-panel; tapt "Записать трек"; sleep 3; adb shell input tap 80 322; sleep 6; shot 24-recording
st "with a track being recorded"; adb shell dumpsys activity services $P | grep -E "ServiceRecord|isForeground"
adb shell am force-stop $P; put night '<string name="mode">NIGHT</string>'; put lang '<string name="lang">ro</string>'
run; tapt "Mai mult"; sleep 1; shot 20-more-ro; tapt "Muzică și cărți"; sleep 3; shot 21-list-ro; tapt "Отдельная книга"; sleep 3; shot 22-playing-ro
# ---------- «Music» itself picked as the folder, then the Excel table in it
adb shell am force-stop $P; put lang '<string name="lang">ru</string>'; put night '<string name="mode">DAY</string>'; adb shell rm -f $D/shared_prefs/folder.xml
run; tapt "Ещё"; tapt "Музыка и аудиокниги"; sleep 2; tapt "Выбрать папку"; sleep 5; tapt "Music"; sleep 3; shot 30-music-root
find "USE THIS FOLDER"; [ "$(cat /tmp/xy)" = "0 0" ] && tapt "Use this folder" || tapt "USE THIS FOLDER"
sleep 3; tapt "ALLOW"; sleep 5; shot 31-music-list; back; sleep 1; tapt "Рюкзак в Excel"; sleep 2; shot 32-excel-off; tapt "Включить"; sleep 6; shot 33-excel-on
echo "CHECK files in Music:"; adb shell ls /sdcard/Documents/Rucksaga /sdcard/Documents/Rucksaga/Music
back; sleep 1; tapt "Музыка и аудиокниги"; sleep 3; shot 34-no-excel-in-player; tapt "Отдельная книга"; sleep 3; st "plays with Music as the root"
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -80
set +x
for f in $OUT/*.png; do n=$(basename $f .png); convert $f -resize 540x -quality 70 /tmp/$n.jpg; echo "@@BEGIN $n"; base64 -w 3000 /tmp/$n.jpg; echo "@@END"; done
