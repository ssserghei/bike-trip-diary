package md.serghei.tripdiary

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.SoundPool
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Sounds of the app: short nature recordings (res/raw/snd_*.ogg, all CC0, sources in README).
 * The pulse alarms stay synthesised square waves on purpose: they must be heard on the move.
 */
object Sfx {
    /** [res] is the recording; the pulse alarms have none and are synthesised. */
    enum class Kind(val res: Int = 0) {
        ADD(R.raw.snd_add), EAT(R.raw.snd_eat), DRINK(R.raw.snd_drink), LOSE(R.raw.snd_lose), GIVE(R.raw.snd_give), GET(R.raw.snd_get),
        /** A message came in the party chat */
        MSG(R.raw.snd_msg),
        JOIN(R.raw.snd_join), EQUIP(R.raw.snd_equip), CRAFT(R.raw.snd_craft), WASH(R.raw.snd_wash),
        FAIL(R.raw.snd_fail),
        HR_HIGH, HR_LOW
    }

    private const val RATE = 22050

    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private var pool: SoundPool? = null
    private val ids = HashMap<Kind, Int>()
    private val last = HashMap<Kind, Long>()

    /** The sound for what was just eaten or drunk; nothing of it means things were only put in the bag. */
    fun taken(items: List<Item>): Kind = when {
        items.isEmpty() -> Kind.ADD
        items.all { it.cat == ItemCat.WATER } -> Kind.DRINK
        else -> Kind.EAT
    }

    /** Loads the recordings once; until they are loaded a sound is simply skipped. */
    @Synchronized
    fun init(ctx: Context) {
        if (pool != null) return
        val p = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(attributes).build()
        for (k in Kind.entries) if (k.res != 0) ids[k] = p.load(ctx.applicationContext, k.res, 1)
        pool = p
    }

    /** [force] plays even with game sounds switched off (alarms the user set up on purpose). */
    fun play(kind: Kind, force: Boolean = false) {
        if (!Hero.sound && !force) return
        if (kind.res == 0) alarm(kind) else nature(kind)
    }

    @Synchronized
    private fun nature(kind: Kind) {
        val now = SystemClock.elapsedRealtime()
        // Several messages at once are one bird, not a flock; quick taps on "+" still sound each
        val gap = if (kind == Kind.MSG || kind == Kind.GET || kind == Kind.JOIN) 900L else 60L
        if (now - (last[kind] ?: -gap) < gap) return
        last[kind] = now
        // A slightly different pitch each time, so that a repeated sound does not tire
        val rate = 0.96f + Random.nextFloat() * 0.08f
        ids[kind]?.let { pool?.play(it, 1f, 1f, 1, 0, rate) }
    }

    private fun alarm(kind: Kind) {
        Thread {
            runCatching {
                val pcm = if (kind == Kind.HR_HIGH) {
                    // pulse too high: three sharp high beeps
                    notes(1760.0 to 120, 0.0 to 60, 1760.0 to 120, 0.0 to 60, 1760.0 to 220)
                } else {
                    // pulse too low: two slow low beeps
                    notes(440.0 to 220, 0.0 to 100, 330.0 to 320)
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(pcm.size * 1000L / RATE + 100)
                track.release()
            }
        }.start()
    }

    private fun notes(vararg n: Pair<Double, Int>): ShortArray {
        val out = ArrayList<Short>()
        for ((f, ms) in n) {
            val len = RATE * ms / 1000
            for (i in 0 until len) {
                val sq = if (f == 0.0) 0.0 else if (sin(2 * PI * f * i / RATE) >= 0) 1.0 else -1.0
                val env = 1.0 - i.toDouble() / len * 0.7
                out += (sq * env * 5000).toInt().toShort()
            }
        }
        return out.toShortArray()
    }
}
