package md.serghei.tripdiary

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/**
 * Short retro game sounds, synthesised on the fly (square waves and noise),
 * so there are no borrowed sound files.
 */
object Sfx {
    enum class Kind { ADD, EAT, LOSE, GIVE, GET, JOIN, EQUIP, CRAFT, FAIL, HR_HIGH, HR_LOW }

    private const val RATE = 22050

    /** [force] plays even with game sounds switched off (alarms the user set up on purpose). */
    fun play(kind: Kind, force: Boolean = false) {
        if (!Hero.sound && !force) return
        Thread {
            runCatching {
                val pcm = when (kind) {
                    // "coin": two quick high notes
                    Kind.ADD -> notes(988.0 to 70, 1319.0 to 260)
                    // "chomp": three short bursts
                    Kind.EAT -> chomp()
                    // falling "whoop"
                    Kind.LOSE -> sweep(700.0, 140.0, 320)
                    // hand over: rising arpeggio
                    Kind.GIVE -> notes(523.0 to 70, 659.0 to 70, 784.0 to 70, 1047.0 to 200)
                    // received: arpeggio down and up
                    Kind.GET -> notes(1047.0 to 70, 784.0 to 70, 1047.0 to 70, 1568.0 to 220)
                    // someone joins: small fanfare
                    // put on armour: low thud and a ring
                    Kind.EQUIP -> notes(196.0 to 60, 392.0 to 50, 784.0 to 180)
                    // sparkle: fast arpeggio up
                    Kind.CRAFT -> notes(784.0 to 50, 988.0 to 50, 1175.0 to 50, 1568.0 to 50, 1976.0 to 220)
                    // nope: low buzz
                    Kind.FAIL -> notes(110.0 to 120, 98.0 to 200)
                    // pulse too high: three sharp high beeps
                    Kind.HR_HIGH -> notes(1760.0 to 120, 0.0 to 60, 1760.0 to 120, 0.0 to 60, 1760.0 to 220)
                    // pulse too low: two slow low beeps
                    Kind.HR_LOW -> notes(440.0 to 220, 0.0 to 100, 330.0 to 320)
                    Kind.JOIN -> notes(523.0 to 110, 523.0 to 110, 523.0 to 110, 698.0 to 380)
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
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

    private fun sweep(from: Double, to: Double, ms: Int): ShortArray {
        val len = RATE * ms / 1000
        var phase = 0.0
        return ShortArray(len) { i ->
            val f = from + (to - from) * i / len
            phase += 2 * PI * f / RATE
            val sq = if (sin(phase) >= 0) 1.0 else -1.0
            (sq * (1.0 - i.toDouble() / len) * 5000).toInt().toShort()
        }
    }

    private fun chomp(): ShortArray {
        val rnd = java.util.Random(7)
        val out = ArrayList<Short>()
        repeat(3) {
            val len = RATE * 60 / 1000
            for (i in 0 until len) {
                val env = 1.0 - i.toDouble() / len
                out += ((rnd.nextDouble() * 2 - 1) * env * 6000).toInt().toShort()
            }
            repeat(RATE * 50 / 1000) { out += 0 }
        }
        return out.toShortArray()
    }
}
