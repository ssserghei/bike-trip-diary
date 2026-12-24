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
# The database as build 65 left it: the new build has to upgrade it on its first start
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

# ---------- the map and the party
adb shell cmd location set-location-enabled true
run; gps; sleep 4; shot 01-map-far
tapt "◎"; sleep 5; shot 02-map-mates
adb shell input tap 540 870; sleep 1; shot 03-mate-touched
has "Ана Быстрая" || { echo "the map is not on me yet"; sleep 5; buttons; gps; tapt "◎"; sleep 6; shot 02-map-mates; adb shell input tap 540 870; sleep 1; shot 03-mate-touched; }
sleep 5
adb shell input tap 540 1313; sleep 2; shot 04-crowd
if has "Чат"; then tapt "Чат"; else buttons; tapt "💬"; fi
sleep 2; shot 05-chat
tapt "Сообщение"; sleep 3; adb shell input text "Privet"; sleep 2; shot 06-chat-keyboard
tapt "➤"; sleep 1; shot 07-chat-sent
hidekb; sleep 1
tapt "＋"; sleep 1; shot 08-chat-plus
tapt "Вещь из рюкзака"; sleep 2; shot 09-chat-things
tapt "Батончик"; sleep 1; tapt "＋" 0; shot 10-chat-thing-picked
tapt "➤"; sleep 2; shot 11-chat-gift-sent
tapt "⚙"; sleep 2; shot 12-chat-settings; closeif "Настройки отряда"
tapt "Видят"; sleep 1; shot 13-chat-hidden; tapt "Скрыт"; sleep 1
adb shell input swipe 540 900 540 1500 300; sleep 1; shot 14-chat-older
tapt "Показать на карте"; sleep 9; shot 15-place-shown
adb shell input tap 300 700; sleep 2
adb shell input tap 300 700; sleep 2; shot 16-map-clean
adb shell input tap 300 700; sleep 2; shot 17-map-back
buttons
# ---------- recording: battery switch, the sip from the notification, the clean map while recording
tapt "⏺"; sleep 1; shot 18-rec-closed
tapt "Беречь батарею"; sleep 1; shot 19-rec-battery
tapt "Записать трек"; sleep 4; shot 20-recording
adb shell cmd statusbar expand-notifications; sleep 2; shot 21-notification
tapt "Глоток"; sleep 2; shot 22-notification-sip
adb shell cmd statusbar collapse; sleep 2; shot 23-after-sip
adb shell input tap 300 1560; sleep 2; shot 24-clean-recording
adb shell input tap 300 1560; sleep 2
find "км/ч"; [ "$(cat /tmp/xy)" != "0 0" ] && adb shell input tap $(cat /tmp/xy); sleep 2; shot 25-rec-open
tapt "Стоп"; tapt "Закончить" 1; sleep 2; shot 25a-stopped   # the first match is the title of the question
find "▲"; [ "$(cat /tmp/xy)" != "0 0" ] && adb shell input tap $(cat /tmp/xy); sleep 1
# ---------- the map buttons: one-touch sip with «Отменить» (the message stays ten seconds), the stop
sleep 8; buttons
tapt "Глоток"; shot 26-sip
tapt "Отменить"; sleep 2; shot 27-sip-undone; sleep 5
tapt "Привал"; sleep 2; shot 28-rest; slide 0 0.97 0.4; slide 1 0.97 0.5; shot 29-rest-moved; tapt "Готово"; shot 30-rest-done
tapt "Отменить"; sleep 2; shot 30a-rest-undone; sleep 5
closeif "Сдвинь ползунок"
# ---------- the bag
tapt "Рюкзак"; sleep 3; shot 31-bag
tapt "Печенье"; sleep 1; shot 32-card
tapt "Съел 1"; tapt "Отменить"; sleep 2; shot 33-undone; sleep 4
tapt "Печенье"; sleep 1; slide 0 0.66 0.3; shot 35-card-slid; closeif "Изменить"
tapt "Кофе"; sleep 1; shot 36-card-coffee; closeif "Изменить"
drag "Орехи" "Съесть" 0 0 37-drag-zones; shot 38-ate-by-drag; sleep 9
drag "Чай" "Выбросить"; shot 39-ended-removed; sleep 9
# eaten to the last piece: the cell turns pale and goes to the end of its category; «Отменить» brings it back to its place
tapt "Батончик"; sleep 1; tapt "Съел всё"; shot 39a-eaten-up; tapt "Отменить"; sleep 2; shot 39b-eaten-up-undone; sleep 5
adb shell input swipe 540 1700 540 1000 400; sleep 1; shot 40-bag-lower
tapt "Горелка"; sleep 1; shot 41-card-gear; closeif "Изменить"
drag "Трусы" "Выбросить"; shot 42-ghost-removed; sleep 9
drag "Нож" "Горелка" 0 40 43-drag-reorder; shot 44-reordered; sleep 4; shot 44a-reordered-later
tapt "＋"; sleep 1; shot 45-plus-sheet; tapt "Из готового набора"; sleep 3; shot 46-kit
adb shell input swipe 540 600 540 1500 300; sleep 1
tapt "ОсновнаяПВД"; sleep 1; shot 47-layout-menu; tapt "Переименовать"; sleep 1; shot 48-rename; tapt "Отмена"
tapt "ОсновнаяПВД"; sleep 1; tapt "Новая раскладка"; sleep 1; shot 49-new-layout
# an empty layout: what it says and offers; then back to the layout with things
tapt "Лёгкий"; tapt "Создать"; sleep 2; shot 49a-empty-layout
adb shell input swipe 540 1500 540 700 300; sleep 1; shot 49b-empty-lower
tapt "Лёгкий"; sleep 1; tapt "ОсновнаяПВД"; sleep 2; shot 49c-back
tapt "Действия"; sleep 1; shot 50-actions; closeif "Сборы"
# ---------- maps without the internet: the list of countries, the hiking kind, a download that goes on in its row
tapt "Ещё"; sleep 2; tapt "Карты без интернета"; sleep 3; shot 51-maps
tapt "Походная"; sleep 2; shot 52-maps-hiking
tapt "Скачать"; sleep 2; has "Всё равно скачать" && tapt "Всё равно скачать"; sleep 8; shot 53-maps-downloading
tapt "Пауза"; sleep 2; shot 54-maps-paused
# ---------- another language and the night
adb shell am force-stop $P; put night '<string name="mode">NIGHT</string>'; put lang '<string name="lang">ro</string>'
run; sleep 4; shot 55-map-ro; tapt "◎"; sleep 3
adb shell input tap 540 1313; sleep 2; shot 56-crowd-ro
if has "Chat"; then tapt "Chat"; else buttons; tapt "💬"; fi
sleep 3; shot 57-chat-ro
has "←" && back
tapt "Rucsac"; sleep 2; shot 58-bag-ro
tapt "Biscuiți"; sleep 1; shot 59-card-ro
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -80
set +x
for f in $OUT/*.png; do n=$(basename $f .png); convert $f -resize 540x -quality 70 /tmp/$n.jpg; echo "@@BEGIN $n"; base64 -w 3000 /tmp/$n.jpg; echo "@@END"; done
