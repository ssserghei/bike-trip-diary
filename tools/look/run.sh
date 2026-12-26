set -x
P=md.serghei.tripdiary; OUT=/tmp/shots; mkdir -p $OUT
sudo apt-get install -y imagemagick zbar-tools >/dev/null 2>&1
(cd server && timeout 2400 npx wrangler dev --local --port 8787 > /tmp/box.log 2>&1 &)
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
put box '<string name="host">http://10.0.2.2:8787</string>'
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

adb shell cmd location set-location-enabled true
F="node tools/look/friends.mjs"
for k in $(seq 1 40); do curl -s -o /dev/null http://127.0.0.1:8787/ && break; sleep 1; done
link() { adb shell "am start -n $P/.MainActivity -a android.intent.action.VIEW -d '$1'"; sleep ${2:-4}; }
mine() { adb exec-out cat $D/shared_prefs/box.xml | python3 -c "
import sys,re,html,json
o=json.loads(html.unescape(re.search(r'name=\"state\">(.*?)</string>',sys.stdin.read(),re.S)[1])); i=o.get('invite')
print('http://10.0.2.2:8787/o/%s/%s#%s'%(o['party'],i['id'],i['key']) if i else '')"; }
URL=$($F make)
run; gps
link "$URL"; shot 01-join; tapt "Вступить"; sleep 5; shot 02-joined
$F say; $F state; sleep 20; shot 03-letters
adb shell input tap 400 2230; sleep 2; adb shell input text "Ok"; sleep 1; dump
find "Ok"; adb shell input tap 1000 $(cut -d' ' -f2 /tmp/xy); sleep 9; hidekb; sleep 1; shot 04-sent; sleep 14; $F read; shot 05-filed
adb shell input tap 1015 210; sleep 3; shot 06-people-member
$F owner; sleep 20; shot 07-people-owner
tapt "Дима"; shot 08-person; tapt "Сделать админом"; sleep 4; shot 09-admin
tapt "＋ Пригласить"; sleep 2; shot 10-invite
seekq() { find "Впускать только"; read X Y < /tmp/xy; adb shell input tap 960 $((Y+30)); sleep 4; }
seekq; shot 11-consent; tapt "Показать QR"; sleep 2; shot 12-qr
zbarimg -q $OUT/12-qr.png | sed 's/^/@@F qr /'; L=$(mine); echo "@@F link $L"
$F ask "$L"; back; sleep 20; shot 13-asks; tapt "Впустить"; sleep 5; shot 14-let-in; $F asked
tapt "Дима"; tapt "Убрать из отряда"; shot 15-sure; tapt "Да"; sleep 5; shot 16-removed
back; sleep 1; shot 17-chat
link "$($F other)"; shot 18-other; tapt "Выйти и вступить"; sleep 5; shot 19-moved
back; sleep 1; tapt "Ещё"; sleep 1; tapt "Отряд"; sleep 2; shot 20-more; adb shell input swipe 540 1700 540 700 500; sleep 1; shot 21-more-down
link "http://10.0.2.2:8787/o/AAAAAAAAAAAA/none1#AAAAAAAAAAAAAAAAAAAAAA"; shot 22-dead; back
# A newcomer: the app was just installed, no hero yet, and the first thing is the link
adb shell pm clear $P; sleep 1; for x in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$x; done
adb shell mkdir -p $D/shared_prefs; put box '<string name="host">http://10.0.2.2:8787</string>'; adb shell "chown -R $U:$U $D/shared_prefs; restorecon -R $D"
link "$($F other)" 10; shot 23-newcomer; dump; grep -o 'text="[^"]\+"' /tmp/u.xml | head -30 | sed 's/^/@@F new /'
tail -5 /tmp/box.log; pkill -f "wrangler dev"; pkill workerd   # a server left running keeps the job from ending
adb logcat -d | grep -A25 "FATAL EXCEPTION" | head -80
set +x
for f in $OUT/*.png; do n=$(basename $f .png); convert $f -resize 540x -quality 70 /tmp/$n.jpg; echo "@@BEGIN $n"; base64 -w 3000 /tmp/$n.jpg; echo "@@END"; done
