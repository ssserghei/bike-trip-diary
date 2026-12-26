set -x
P=md.serghei.tripdiary; D=/data/data/$P
adb root; sleep 5; adb wait-for-device
adb install -g app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n $P/.MainActivity; sleep 8; adb shell am force-stop $P
U=$(adb shell stat -c %u $D | tr -d '\r')
put() { printf '<?xml version="1.0" encoding="utf-8"?>\n<map>%s</map>' "$2" > /tmp/x.xml; adb push /tmp/x.xml $D/shared_prefs/$1.xml; adb shell "chown $U:$U $D/shared_prefs/$1.xml; chmod 660 $D/shared_prefs/$1.xml"; }
put hero '<string name="name">Герой</string><string name="avatar">🧝</string>'
put tour '<boolean name="offered" value="true" />'
put update '<boolean name="auto" value="false" />'
put lang '<string name="lang">ru</string>'
adb logcat -c
adb shell am start -W -n $P/.MainActivity; sleep 12
echo "PID $(adb shell pidof $P)"
adb logcat -d | grep -iE "FATAL|AndroidRuntime|SoundPool|StreamManager|OggVorbis|MediaExtractor|sample .* (failed|not)" | head -60
adb shell dumpsys media.audio_flinger | grep -iE "active tracks|$P" | head
adb shell dumpsys audio | grep -iE "SoundPool|u/pid:$U" | head
echo "ALIVE $(adb shell pidof $P)"
