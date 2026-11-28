package app.lumen.launcher

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * Soft UI sounds. Moving along a row walks up a pentatonic scale, so browsing
 * plays a small melody that never sounds wrong.
 *
 * The tones are synthesised once into small WAV files and played through one
 * SoundPool with at most four voices: a launcher runs all day, so it must not
 * hold an audio track per tone. Nothing is created while sounds are off, and
 * everything after the first call runs on one worker thread.
 */
class UiSound(context: Context, private val prefs: Prefs) {
    private val dir = File(context.cacheDir, "sounds")
    private val exec = Executors.newSingleThreadScheduledExecutor()
    @Volatile private var released = false

    // worker thread only
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()
    private val loaded = HashSet<Int>()
    private val waiting = HashMap<Int, Float>()

    fun tick(i: Int) = play(PENTA[Math.floorMod(i, PENTA.size)], .12f, .05f)

    fun select() {
        play(0, .5f, .045f)
        play(4, .5f, .038f, 40)
        play(7, .6f, .038f, 80)
        play(12, .7f, .03f, 120)
    }

    fun wake() {
        play(-5, .9f, .035f)
        play(2, .9f, .03f, 140)
        play(7, 1.1f, .03f, 280)
        play(14, 1.3f, .022f, 420)
    }

    fun back() = play(-3, .25f, .035f)

    fun release() {
        released = true
        runCatching {
            exec.execute { pool?.release(); pool = null }
            exec.shutdown()
        }
    }

    private fun play(semi: Int, dur: Float, vol: Float, delayMs: Long = 0) {
        if (!prefs.sounds || released) return
        runCatching { exec.schedule({ runCatching { playNow(semi, dur, vol) } }, delayMs, TimeUnit.MILLISECONDS) }
    }

    private fun playNow(semi: Int, dur: Float, vol: Float) {
        if (released) return
        val p = pool ?: newPool().also { pool = it }
        val id = ids.getOrPut("$semi/$dur") { p.load(file(semi, dur).path, 1) }
        if (id in loaded) p.play(id, vol, vol, 1, 0, 1f) else waiting[id] = vol
    }

    private fun newPool(): SoundPool {
        val p = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
        // the listener runs on the main thread; the bookkeeping stays on the worker
        p.setOnLoadCompleteListener { sp, id, status ->
            runCatching {
                exec.execute {
                    if (status != 0 || released) return@execute
                    loaded += id
                    waiting.remove(id)?.let { v -> sp.play(id, v, v, 1, 0, 1f) }
                }
            }
        }
        return p
    }

    /** The tone as a 16-bit mono WAV in the cache, written once. */
    private fun file(semi: Int, dur: Float): File {
        val f = File(dir, "tone_${semi + 50}_${(dur * 100).toInt()}.wav")
        if (f.exists()) return f
        dir.mkdirs()
        val pcm = synth(semi, dur)
        val b = ByteBuffer.allocate(44 + pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + pcm.size * 2).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(pcm.size * 2)
        for (v in pcm) b.putShort(v)
        val tmp = File(dir, f.name + ".tmp")
        tmp.writeBytes(b.array())
        tmp.renameTo(f)
        return f
    }

    private fun synth(semi: Int, dur: Float): ShortArray {
        val f = 523.25 * 2.0.pow(semi / 12.0)
        val n = (RATE * (dur + .04f)).toInt()
        return ShortArray(n) { i ->
            val t = i.toDouble() / RATE
            val env = if (t < .006) t / .006 else exp(-(t - .006) * 5.5 / dur)
            val s = sin(2 * PI * f * t) + .16 * sin(4 * PI * f * t) * exp(-t * 18) + .05 * sin(6 * PI * f * t) * exp(-t * 30)
            (s * env * .55 * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    private companion object {
        const val RATE = 22_050   // the highest overtone stays well below 11 kHz
        val PENTA = intArrayOf(0, 2, 4, 7, 9, 12, 14, 16, 19, 21, 24)
    }
}
