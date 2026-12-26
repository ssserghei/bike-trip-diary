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
bag() { tapt "Рюкзак"; sleep 2; }

# ---------- clothes far from the hero: while one is held, the hero's bar stands among the targets
adb shell cmd location set-location-enabled true
run; gps; sleep 4; buttons
has "Рюкзак" || { echo "the app is not ready yet"; sleep 6; }
bag; tapt "Понятно"; sleep 1; shot 70-bag-top
# The bag is scrolled down to the clothes: the hero's own row is out of sight above
show "Дождевик" 1100 1500; shot 71-clothes-low
drag "Дождевик" "Надеть на героя" 0 0 72-wear-bar; snap 73-put-on; sleep 6
top; shot 74-hero-wears
# One pair of three: the others stay in the bag
show "Носки" 1100 1500 ; drag "Носки" "Надеть на героя" 0 0 ""; snap 75-socks-on; sleep 6; shot 76-socks-left
# An empty cell: the bar is dim and takes nothing
show "Трусы" 1100 1500; drag "Трусы" "Надеть на героя" 0 0 77-wear-dim; snap 78-wear-dim-after; sleep 6
# A spoon is not worn: no bar for it; the three targets work as before
show "Ложка" 850 1350; drag "Ложка" "Выбросить" 0 0 79-spoon-no-bar; snap 80-spoon-thrown; undo; shot 81-spoon-back
# Next to another thing, into another section, a refusal: as before
show "Нож" 850 1350; drag "Нож" "Палатка" 0 0 ""; snap 82-moved-by-drag; undo; shot 83-moved-back
top; show "Сыр" 600 1350; drag "Сыр" "Вода в бутылке" 0 0 ""; snap 84-drag-refused; sleep 6
show "Чай" 600 1350; drag "Чай" "На землю" 0 0 85-drag-dim; snap 86-drag-dim-after; sleep 6
# The hero's own card still takes a thing when it is in sight: it is opened, and the sections above the clothes are folded away
top; tapx "🧝"; sleep 1
tapt "🍞 Еда"; tapt "💧 Вода и напитки"; tapt "💊 Аптечка"; tapt "🧼 Гигиена"; tapt "🧴 Расходники"; sleep 1; shot 87-hero-card
drag "утболка" "Стопы" 0 0 88-onto-hero-card; snap 89-shirt-on; sleep 6; shot 90-hero-card-after
# Taking off: a touch on the thing in the hero's card opens its own card
tapx "🧥"; sleep 2; shot 91-card-worn; tapt "Снять"; sleep 2; shot 92-taken-off
tapx "▴"; sleep 1
# ---------- another language and the night
adb shell am force-stop $P; put night '<string name="mode">NIGHT</string>'; put lang '<string name="lang">ro</string>'
run; sleep 2; tapt "Rucsac"; sleep 3
drag "🩳" "Pune pe erou" 0 0 93-wear-bar-ro-night; snap 94-put-on-ro-night; sleep 6
adb shell am force-stop $P; put night '<string name="mode">DAY</string>'; put lang '<string name="lang">en</string>'
run; sleep 2; tapt "Backpack"; sleep 3
drag "🧥" "Put on the hero" 0 0 95-wear-bar-en; snap 96-put-on-en; sleep 3
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -80
set +x
for f in $OUT/*.png; do n=$(basename $f .png); convert $f -resize 540x -quality 70 /tmp/$n.jpg; echo "@@BEGIN $n"; base64 -w 3000 /tmp/$n.jpg; echo "@@END"; done
