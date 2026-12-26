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

# ---------- the map: «Привал» has left it; «Событие» starts with buying and leads to the bag
adb shell cmd location set-location-enabled true
run; gps; sleep 4; buttons; shot 01-map
has "Событие" || { echo "the map is not ready yet"; sleep 6; buttons; shot 01-map; }
tapt "Событие"; sleep 2; shot 02-event
tapt "Съел, выпил"; sleep 3; shot 03-bag-note
# ---------- the upgrade has sorted gear and supplies into the new sections; the note tells about it and can take it back
up; up; shot 04-sections-a; up; up; shot 05-sections-b
# «Вернуть как было» sits next to «Понятно»: a slip of the finger is taken back with «Отменить» (the strip stays for 10 s)
top; tapt "Вернуть как было"; snap 06-sections-undone
undo; shot 07-bag-top; up; up; shot 07b-sections-again; top

# ---------- a stop: a touch on a drink opens the panel at the bottom; nothing is written before the one button
tile "Вода в бутылке"; sleep 1; shot 08-panel
slide 0 0.97 0.62; shot 09-panel-drank
tile "Печенье"; tapx "Съел 1"; sleep 1; shot 10-second-thing
tapx "✕"; sleep 1; shot 11-stop-waits
tapt "Записать привал"; snap 12-stop-written
undo; shot 13-stop-undone
sleep 6
# One sip, written for good: the bottle is not full any more
tile "Вода в бутылке"; tapt "Глоток"; sleep 1; shot 14-sip-marked; tapt "Записать: выпил"; sleep 10
# ---------- the word is a choice: eaten, or simply less taken along; to the right is «put in more»
tile "Орехи"; slide 0 0.97 0.5; tapt " г ▾"; sleep 1; shot 15-verb-menu
tapt "Не ел"; sleep 1; shot 16-less-taken
tapt "Как было"; sleep 1
tapx "＋"; tapx "＋"; sleep 1; shot 17-put-in-more
# Put in more: where it came from is one touch away, and the purchase starts with that thing and that amount
tapt "Купил: цена"; sleep 2; shot 17b-buy-with-amount; back; sleep 1; shut
# ---------- leaving the bag writes what was marked by itself
tile "Батончик"; tapx "Съел 1"; sleep 1; tapt "Карта"; sleep 2; shot 18-written-on-leaving
sleep 9; bag
# Leaving the app does the same: what was marked is not lost
tile "Кофе"; tapx "Выпил 1"; sleep 1; adb shell input keyevent 3; sleep 4; run; shot 18b-written-on-home; sleep 5
# ---------- things carry their state in the name and in the look; a rotten apple can be eaten, and it costs
top; shot 19-shabby-food
tile "Гнилое"; sleep 1; shot 20-rotten-panel
tapx "Съел 1"; sleep 1; tapt "Записать: съел"; sleep 1; shot 21-ate-rotten; sleep 9
tile "Заплесн"; sleep 1; shot 22-moldy-panel
# A stop of two things, one of them spoiled: what it has cost is said first
tapx "Съел 1"; sleep 1; tile "Вода в бутылке"; tapt "Глоток"; sleep 1; tapt "Записать привал"; snap 22b-stop-with-moldy; undo; sleep 1
tile "Заплесн"; sleep 1; tapt "Выбросить"; snap 23-moldy-thrown; undo; shot 23b-moldy-back; shut
show "Дождевик"; shot 24-shabby-clothes
tapt "ермоноски"; sleep 2; shot 25-card-socks; back
# ---------- the card: the section under the name is a choice
show "Верёвка" 640 1500; tapt "Верёвка"; sleep 1; tapt "Снаряжение ▾"; sleep 1; shot 26-section-menu
tapt "Ночёвка"; sleep 2; shot 27-section-changed; back; sleep 8
# ---------- dragging: three targets, none of them «Съесть»; a thing let go over a thing of another section moves there
show "Ложка" 850 1350; drag "Ложка" "Выбросить" 0 0 28-drag-targets; snap 29-thrown; undo; shot 29b-thrown-back
show "Нож" 850 1350; drag "Нож" "Палатка" 0 0 30-drag-over-thing; snap 31-moved-by-drag; undo; shot 31b-moved-back
show "Нож" 850 1350; drag "Нож" "Палатка" 0 0 ""; sleep 9
top; show "Сыр" 600 1350; drag "Сыр" "Вода в бутылке" 0 0 ""; shot 32-drag-refused; sleep 5
# An empty cell: there is nothing to hand over or to leave, those targets are dim and take nothing
show "Чай" 600 1350; drag "Чай" "На землю" 0 0 33-drag-dim; shot 34-drag-dim-after; sleep 5
# ---------- «＋»: buying on the road and filling up water come first
top; tapx "＋"; sleep 1; shot 35-add-sheet
tapt "Набрал воды"; sleep 2; shot 36-water
tapt "До полной"; sleep 1; shot 37-water-to-full
tapt "Готово: записать"; sleep 2; shot 38-water-written; sleep 9
# One purchase of two things with one sum, one pie eaten on the spot; «съел сразу» starts at «ничего»
tapx "＋"; sleep 1; tapt "Купил в дороге"; sleep 2; shot 39-buy-empty
tapt "🥟 Пирожок"; sleep 1; tapx "4"; sleep 1; shot 40-buy-nothing-eaten
tapx "1" -1; sleep 1; shot 41-buy-one-eaten
up 1400 800; tapt "Ещё вещь из этой покупки"; sleep 1; tapt "🚰 Вода в бутылке"; sleep 1; tapx "500 мл"; sleep 1
up 1400 800; typein "ЗАПЛАТИЛ" 55; shot 42-buy-two-things
tapt "Готово: записать"; snap 43-bought
undo; shot 44-buy-undone; tapt "Дневник"; sleep 2; shot 44b-diary-after-undo; bag
# The same purchase once more, for good: the diary and the bag keep it
tapx "＋"; sleep 1; tapt "Купил в дороге"; sleep 2
tapt "🥟 Пирожок"; sleep 1; tapx "4"; sleep 1; tapx "1" -1; sleep 1
up 1400 800; tapt "Ещё вещь из этой покупки"; sleep 1; tapt "🚰 Вода в бутылке"; sleep 1; tapx "500 мл"; sleep 1
up 1400 800; typein "ЗАПЛАТИЛ" 55; tapt "Готово: записать"; sleep 1; shot 44c-bought-again; sleep 9
# Got for nothing, a thing the bag does not know, all of it eaten at once
tapx "＋"; sleep 1; tapt "Купил в дороге"; sleep 2; tapt "🎁 Бесплатно"; sleep 1
typein "" Burger; shot 45-free-new-thing
tapt "Поправить"; sleep 1; shot 46-new-thing-tune; tapx "Готово"; sleep 1
tapx "2"; sleep 1; tapx "1" -1; sleep 1; shot 47-free-one-eaten
tapt "Готово: записать"; sleep 2; shot 48-free-written; sleep 9
# From the panel of a thing: the purchase starts with that thing; this one stays, for the diary
tile "Печенье"; tapt "Купил ещё"; sleep 2; shot 49-buy-from-panel
tapx "2"; sleep 1; up 1400 800; typein "ЗАПЛАТИЛ" 30; tapt "Готово: записать"; sleep 2; shot 50-bought-kept; sleep 9; shut
# ---------- a new thing: kitchen and hygiene ask whether it is used up
top; tapx "＋"; sleep 1; tapt "Новая вещь из дома"; sleep 2; tapt "Кухня"; sleep 1; shot 51-editor-kitchen; tapt "Отмена"; sleep 1
# ---------- the same from the map; the chat still reads a thing handed over by a phone with an older build
# Bought and eaten to the last crumb: nothing goes into the bag, the price sits on the diary line of the food
tapt "Карта"; sleep 3; buttons; tapt "Событие"; sleep 2; tapt "Купил, набрал"; sleep 2; shot 52-buy-from-map
tapt "🥟 Пирожок"; sleep 1; tapx "2"; sleep 1; tapx "всё"; sleep 1; up 1400 800; typein "ЗАПЛАТИЛ" 20; shot 52b-all-eaten
tapt "Готово: записать"; sleep 2; shot 52c-all-eaten-written; sleep 8
buttons; tapt "💬"; sleep 3; shot 53-chat-old-gift; back; sleep 1
tapt "Дневник"; sleep 3; shot 55-diary; up; shot 56-diary-b
# ---------- another language and the night
adb shell am force-stop $P; put night '<string name="mode">NIGHT</string>'; put lang '<string name="lang">ro</string>'
run; sleep 2; tapt "Rucsac"; sleep 3; shot 57-bag-ro-night
show "🍪"; tapt "🍪"; sleep 1; slide 0 0.97 0.5; shot 58-panel-ro-night; tapt "↩"; sleep 1; shut
tapx "＋"; sleep 1; shot 59-add-ro-night; tapt "Cumpărat pe drum"; sleep 2; shot 60-buy-ro-night
adb shell am force-stop $P; put night '<string name="mode">DAY</string>'; put lang '<string name="lang">en</string>'
run; sleep 2; tapt "Backpack"; sleep 3; shot 61-bag-en
show "🍎"; tapt "🍎"; sleep 1; shot 62-panel-en; shut
tapt "Diary"; sleep 3; shot 63-diary-en
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -80
set +x
for f in $OUT/*.png; do n=$(basename $f .png); convert $f -resize 540x -quality 70 /tmp/$n.jpg; echo "@@BEGIN $n"; base64 -w 3000 /tmp/$n.jpg; echo "@@END"; done
