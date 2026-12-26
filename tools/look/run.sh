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
python3 tools/look/seed.py party > /tmp/party.xml; putf party /tmp/party.xml
python3 tools/look/seed.py squad > /tmp/squad.xml; putf squad /tmp/squad.xml
# The database as build 65 left it: the new build has to upgrade it on its first start and sort the things into the new sections
python3 tools/look/seed.py > /tmp/seed.sql; adb push /tmp/seed.sql /data/local/tmp/seed.sql
seed() { adb shell am force-stop $P; adb shell "rm -f $D/databases/diary.db* $D/shared_prefs/sections.xml; sqlite3 $D/databases/diary.db < /data/local/tmp/seed.sql; chown -R $U:$U $D/databases; restorecon -R $D"; }
seed
texts() { # what the screen says, for the log: the words can be checked without reading a picture
  python3 - "$1" <<'PY'
import sys,re,html
s=open('/tmp/u.xml',encoding='utf-8').read(); r=[]
for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s):
    t=html.unescape(m[1]).replace('\n',' / ')
    if t and int(m[4])>int(m[2]) and int(m[5])>int(m[3]): r.append(t)
print('@@T',sys.argv[1]+':',' | '.join(r)[:6000])
PY
}
shot() { adb exec-out screencap -p > $OUT/$1.png; dump; texts "$1"; }
# The strip with «Отменить» stays for 10 s, and reading the screen takes a good part of that: before taking an action back
# only a picture is taken, and «Отменить» is touched where the strip always puts it, without looking for it
snap() { adb exec-out screencap -p > $OUT/$1.png; }
# Then the strip «Отменил: всё как было» is waited out: what lies under a strip is missing from the dump of the screen
undo() { echo "tap Отменить (where the strip puts it) at 694 350"; adb shell input tap 694 350; sleep 6; }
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
find() { # centre of a node whose text contains $1 → /tmp/xy ("0 0" when there is none). $2: which one, -1 the last. $3 = x: the whole text
  dump
  python3 - "$1" "${2:-0}" "${3:-}" > /tmp/xy <<'PY'
import sys,re,html
s=open('/tmp/u.xml',encoding='utf-8').read(); r=[]
for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s):
    t=html.unescape(m[1]); b=[int(m[k]) for k in (2,3,4,5)]
    # A node scrolled out of sight has no size
    if b[2]<=b[0] or b[3]<=b[1]: continue
    if (t==sys.argv[1]) if sys.argv[3]=='x' else (sys.argv[1] in t): r.append(((b[0]+b[2])//2,(b[1]+b[3])//2))
n=int(sys.argv[2])
print(*(r[n] if -len(r)<=n<len(r) else (0,0)))
PY
}
# Not found: a message strip may lie over it for a few seconds more, so it is looked for once again
tapt() { find "$1" "${2:-0}"; [ "$(cat /tmp/xy)" = "0 0" ] && { sleep 4; find "$1" "${2:-0}"; }; echo "tap $1 at $(cat /tmp/xy)"; [ "$(cat /tmp/xy)" != "0 0" ] && adb shell input tap $(cat /tmp/xy); sleep 2; }
tapx() { find "$1" "${2:-0}" x; [ "$(cat /tmp/xy)" = "0 0" ] && { sleep 4; find "$1" "${2:-0}" x; }; echo "tap =$1 at $(cat /tmp/xy)"; [ "$(cat /tmp/xy)" != "0 0" ] && adb shell input tap $(cat /tmp/xy); sleep 2; }
field() { # the text field under the words $1 (the first field of the screen when $1 is empty) → /tmp/xy
  dump
  python3 - "$1" > /tmp/xy <<'PY'
import sys,re,html
s=open('/tmp/u.xml',encoding='utf-8').read(); y=0 if not sys.argv[1] else None
for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s):
    if y is None and sys.argv[1] in html.unescape(m[1]) and int(m[4])>int(m[2]): y=int(m[5])
r=[m for m in re.finditer(r'<node [^>]*?class="android.widget.EditText"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s) if int(m[3])>int(m[1]) and int(m[4])>int(m[2])]
r=[m for m in r if y is not None and int(m[2])>=y-10]
print((int(r[0][1])+int(r[0][3]))//2,(int(r[0][2])+int(r[0][4]))//2) if r else print(0,0)
PY
}
typein() { field "$1"; echo "type $2 into the field under '$1' at $(cat /tmp/xy)"; [ "$(cat /tmp/xy)" != "0 0" ] && { adb shell input tap $(cat /tmp/xy); sleep 2; adb shell input text "$2"; sleep 1; hidekb; sleep 1; }; }
back() { adb shell input keyevent 4; sleep 1; }
has() { find "$1"; [ "$(cat /tmp/xy)" != "0 0" ]; }
hidekb() { adb shell dumpsys input_method | grep -q "mInputShown=true" && back; }
up() { adb shell input swipe 540 ${1:-1500} 540 ${2:-900} 400; sleep 1; }     # the list goes up: what is below comes into sight
top() { for k in 1 2 3 4 5; do adb shell input swipe 540 700 540 1900 150; done; sleep 1; }
show() { # scrolls until the node named $1 lies between y $2 and $3: the part of the bag that neither the notes at the top
  # nor the panel at the bottom cover. The finger moves above the panel; the scenario goes down the bag, «top» takes it back
  LO=${2:-640}; HI=${3:-1100}
  for k in 1 2 3 4 5 6 7 8 9 10 11 12; do
    find "$1"; read X Y < /tmp/xy
    # Not on the screen: a strip at the top may be covering it (the dump leaves out what is covered), so look once more
    # before going down; and when the way down has not found it, start again from the top
    if [ "$Y" = "0" ] && [ "$k" = "1" ]; then sleep 5; find "$1"; read X Y < /tmp/xy; fi
    if [ "$Y" = "0" ] && [ "$k" = "7" ]; then echo "show: back to the top for $1"; top; find "$1"; read X Y < /tmp/xy; fi
    if [ "$Y" = "0" ]; then adb shell input swipe 540 1050 540 550 500
    elif [ "$Y" -gt "$HI" ]; then adb shell input swipe 540 1050 540 $((Y - HI > 330 ? 600 : 800)) 600
    elif [ "$Y" -lt "$LO" ]; then adb shell input swipe 540 700 540 950 600
    else echo "show $1 at $X $Y"; return 0; fi
    sleep 1
  done; echo "show: no $1"; }
tile() { show "$1"; tapt "$1"; }
shut() { find "⋯" 0 x; [ "$(cat /tmp/xy)" != "0 0" ] && tapx "✕"; }   # the panel at the bottom of the bag, if it is open
seek() { # the nth slider on the screen: x1 x2 y → /tmp/sk
  dump
  python3 - "${1:-0}" > /tmp/sk <<'PY'
import sys,re
s=open('/tmp/u.xml',encoding='utf-8').read()
r=[m for m in re.finditer(r'<node [^>]*?class="android.widget.SeekBar"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s) if int(m[3])>int(m[1])]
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
  find "$2" "${3:-0}"; read TX TY < /tmp/xy; echo "drag $1 ($X $Y) to $2 ($TX $TY)"
  [ "$TX $TY" = "0 0" ] && { echo "drag: no $2"; adb shell input motionevent UP $X $((Y-60)); return; }
  TX=$((TX+${4:-0}))
  adb shell input motionevent MOVE $(((X+TX)/2)) $(((Y+TY)/2)); sleep 0.3
  adb shell input motionevent MOVE $TX $((TY+6)); sleep 0.3; adb shell input motionevent MOVE $TX $TY; sleep 0.8
  [ -n "$5" ] && adb exec-out screencap -p > $OUT/$5.png
  adb shell input motionevent UP $TX $TY; sleep 2; }
run() { adb shell am start -n $P/.MainActivity; sleep 8; }

gps() { # the emulator's GPS has to tell its place before the map can go there
  for k in $(seq 1 12); do
    adb emu geo fix 28.857 47.2 >/dev/null
    adb shell dumpsys location 2>/dev/null | grep -q "Location\[gps" && { echo "gps: a fix after $k"; return 0; }
    sleep 2
  done; echo "gps: no fix"; }
buttons() { has "◎" || { adb shell input tap 300 600; sleep 2; }; }   # the map with its buttons, not the clean one
bag() { tapx "Рюкзак"; sleep 2; }


XF=/sdcard/Documents/Rucksaga; F=$XF/Rucksaga.xlsx
pip install openpyxl >/dev/null 2>&1 || pip install --break-system-packages openpyxl >/dev/null 2>&1
get() { adb pull "$F" /tmp/$1.xlsx >/dev/null 2>&1; echo "@@F $1 $(md5sum < /tmp/$1.xlsx)"; }
xl() { python3 tools/look/xl.py "$@"; }
send() { adb push /tmp/$1.xlsx "$F" >/dev/null; }
home() { adb shell input keyevent 3; sleep 4; }
tablepage() { tapt "Действия"; sleep 1; tapt "📊 Таблица Excel"; sleep 2; }
run; sleep 3; bag; tapt "Понятно"
tapt "Ещё"; sleep 2; show "Музыка и аудиокниги" 400 2000; tapt "Музыка и аудиокниги"; sleep 2; shot 00-player-off
tapt "Выбрать папку"; sleep 5; tapt "USE THIS FOLDER"; sleep 3; tapx "ALLOW"; sleep 5; shot 00b-player-on
echo "@@S 0. picked for the player: no table yet"; adb shell ls -la $XF
back; bag; tablepage; shot 01-off; adb shell ls $XF
tapx "Включить"; sleep 5; shot 04-on; adb shell ls -la $XF
get v1; xl show /tmp/v1.xlsx Печенье Батончик Соль Орехи
tapt "Экспорт"; sleep 2; shot 05-export-same; sleep 4
tapt "Импорт"; sleep 2; snap 06-import-none; sleep 4
tapt "Открыть в Excel"; sleep 3; shot 07-open; [ "$(adb shell dumpsys window | grep -c "mCurrentFocus.*$P")" = "0" ] && back; sleep 5
back; sleep 1
bag; echo "@@S 1. a change in the app goes to the file without a question"
tile "Печенье"; tapx "Съел 1"; tapt "Записать"; sleep 6; shot 10-ate
get v2; xl show /tmp/v2.xlsx Печенье
echo "@@S 2. edits in the file: asked on opening, postponed, not overwritten"
home; get v3; cp /tmp/v3.xlsx /tmp/e3.xlsx
xl set /tmp/e3.xlsx Печенье stock 9; xl set /tmp/e3.xlsx Батончик weight 55; xl set /tmp/e3.xlsx Орехи kcal много
xl add /tmp/e3.xlsx Халва 2; xl del /tmp/e3.xlsx Соль; send e3; adb shell md5sum $F
run; shot 20-ask; up; shot 21-ask-b
tapx "Потом"; sleep 1
shut; tile "Печенье"; tapx "Съел 1"; tapt "Записать"; sleep 6; get v4; echo "must be as sent:"; md5sum < /tmp/e3.xlsx
tablepage; shot 22-waiting; tapt "Посмотреть правки"; sleep 2; shot 23-clash; up; shot 24-clash-b
tapt "Импортировать в рюкзак"; snap 25-imported; sleep 6; shot 26-page-after
get v5; xl show /tmp/v5.xlsx Печенье Батончик Соль Орехи Халва
back; sleep 1; shot 27-bag; show "Халва"; shot 28-bag-halva
echo "@@S 3. refused: the file is as the bag, the edits lie next to it"
home; get v6; cp /tmp/v6.xlsx /tmp/e6.xlsx; xl set /tmp/e6.xlsx Халва stock 50; xl del /tmp/e6.xlsx Батончик; send e6
run; shot 30-ask; tapt "Не импортировать"; sleep 1; snap 31-refused; sleep 5
adb shell "ls -la $XF"; get v7; xl show /tmp/v7.xlsx Халва Батончик
C=$(adb shell "ls $XF" | tr -d '\r' | grep "Rucksaga 20" | head -1); adb pull "$XF/$C" /tmp/copy.xlsx >/dev/null; echo "the copy: $C"; xl show /tmp/copy.xlsx Халва Батончик
echo "@@S 4. an old copy from a computer: only what was edited in it"
home; cp /tmp/v1.xlsx /tmp/old.xlsx; xl set /tmp/old.xlsx Сыр note Косичка; send old
run; shot 40-old-copy; tapt "Импортировать в рюкзак"; sleep 7; get v8; xl show /tmp/v8.xlsx Печенье Халва Соль Сыр
home; send v1; run; sleep 3; shot 41-old-untouched; get v9; xl show /tmp/v9.xlsx Печенье Халва Соль
echo "@@S 5. taken back"
home; get v10; cp /tmp/v10.xlsx /tmp/e10.xlsx; xl set /tmp/e10.xlsx Печенье stock 20; send e10
run; tapt "Импортировать в рюкзак"; snap 50-before-undo; undo; sleep 4; get v11; xl show /tmp/v11.xlsx Печенье; shot 51-undone
echo "@@S 6. most of the rows gone; a broken file; no file"
home; get v12; cp /tmp/v12.xlsx /tmp/e12.xlsx; xl cut /tmp/e12.xlsx; send e12; run; shot 60-few; tapt "Не импортировать"; sleep 6
home; head -c 5000 /tmp/v12.xlsx > /tmp/bad.xlsx; send bad; run; shot 61-broken; tapt "Записать файл заново"; sleep 6; get v13; xl show /tmp/v13.xlsx Печенье
home; adb shell rm "$F"; run; sleep 4; adb shell "ls -la $XF"; get v14; xl show /tmp/v14.xlsx Печенье
echo "@@S 7. switched off: neither asked nor written; other languages"
bag; shut; tablepage; tapt "Двусторонняя синхронизация"; sleep 1; shot 70-page; up 1500 500; shot 71-page-b
home; get v15; cp /tmp/v15.xlsx /tmp/e15.xlsx; xl set /tmp/e15.xlsx Печенье stock 31; xl add /tmp/e15.xlsx Мармелад 1; xl del /tmp/e15.xlsx Сыр; send e15; run; shot 72-off-no-ask
shut; tile "Печенье"; tapx "Съел 1"; tapt "Записать"; sleep 6; get v16; echo "must be as sent:"; md5sum < /tmp/e15.xlsx
tablepage; tapt "⬇"; sleep 2; shot 72b-by-hand; tapx "Потом"
adb shell am force-stop $P; put night '<string name="mode">NIGHT</string>'; put lang '<string name="lang">ro</string>'
run; tapx "Rucsac"; sleep 2; tapt "Acțiuni"; sleep 1; tapt "Tabel Excel"; sleep 2; shot 73-page-ro; tapt "⬇"; sleep 2; shot 74-ask-ro
tapx "Mai târziu"; adb shell am force-stop $P; put night '<string name="mode">DAY</string>'; put lang '<string name="lang">en</string>'
run; tapx "Backpack"; sleep 2; tapt "Actions"; sleep 1; tapt "Excel table"; sleep 2; shot 75-page-en; tapt "⬇"; sleep 2; shot 76-ask-en
back; sleep 1; run; tapx "Backpack"; sleep 1; tapt "Actions"; sleep 1; tapt "Excel table"; sleep 2; up; tapt "Turn off"; sleep 2; shot 80-turned-off
back; tapt "More"; sleep 2; show "Music and audiobooks" 400 2000; tapt "Music and audiobooks"; sleep 3; shot 81-player-still-on; back
tapx "Backpack"; sleep 1; tapt "Actions"; sleep 1; tapt "Excel table"; sleep 2; tapx "Turn on"; sleep 4; shot 82-on-again
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -80
set +x
for f in $OUT/*.png; do n=$(basename $f .png); convert $f -resize 540x -quality 70 /tmp/$n.jpg; echo "@@BEGIN $n"; base64 -w 3000 /tmp/$n.jpg; echo "@@END"; done
