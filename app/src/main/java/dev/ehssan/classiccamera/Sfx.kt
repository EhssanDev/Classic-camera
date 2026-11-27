package dev.ehssan.classiccamera

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.Random
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Classic camera sounds, synthesised on first use so the app needs no audio files. */
object Sfx {
    private const val SR = 44100
    private val rnd = Random(11)
    private val cache = HashMap<String, ShortArray>()
    private val exec = Executors.newSingleThreadExecutor()
    @Volatile var enabled = true

    private fun buf(sec: Float) = FloatArray((sec * SR).toInt())

    private fun noise(b: FloatArray, at: Float, decay: Float, amp: Float, lp: Float) {
        val s = (at * SR).toInt()
        var y = 0f
        var i = 0
        val n = (decay * 6 * SR).toInt()
        while (i < n && s + i < b.size) {
            val v = rnd.nextFloat() * 2f - 1f
            y += (v - y) * lp
            b[s + i] += y * exp(-i / (SR * decay)) * amp
            i++
        }
    }

    private fun tone(b: FloatArray, at: Float, dur: Float, f0: Float, f1: Float, amp: Float, decay: Float = 0f) {
        val s = (at * SR).toInt()
        val n = (dur * SR).toInt()
        var ph = 0.0
        for (i in 0 until n) {
            if (s + i >= b.size) break
            val t = i.toFloat() / n
            val f = f0 + (f1 - f0) * t
            ph += 2 * PI * f / SR
            val env = if (decay > 0f) exp(-i / (SR * decay)) else 1f - t * t
            b[s + i] += (sin(ph) * amp * env).toFloat()
        }
    }

    private fun motor(b: FloatArray, at: Float, dur: Float, f0: Float, f1: Float, amp: Float) {
        val s = (at * SR).toInt()
        val n = (dur * SR).toInt()
        var ph = 0.0
        for (i in 0 until n) {
            if (s + i >= b.size) break
            val t = i.toFloat() / n
            val f = f0 + (f1 - f0) * t
            ph += 2 * PI * f / SR
            val am = 0.75f + 0.25f * sin(2 * PI * 32 * i / SR).toFloat()
            val env = minOf(1f, t * 8f) * minOf(1f, (1f - t) * 6f)
            val v = (sin(ph) + 0.5 * sin(2 * ph) + 0.25 * sin(3 * ph)).toFloat()
            b[s + i] += v * amp * am * env + (rnd.nextFloat() - 0.5f) * 0.02f * env
        }
    }

    private fun short(b: FloatArray): ShortArray {
        var peak = 0.001f
        for (v in b) if (kotlin.math.abs(v) > peak) peak = kotlin.math.abs(v)
        val g = if (peak > 0.95f) 0.95f / peak else 1f
        return ShortArray(b.size) { (b[it] * g * 32000f).toInt().coerceIn(-32767, 32767).toShort() }
    }

    private fun ratchet(b: FloatArray, from: Float, to: Float, clicks: Int, amp: Float) {
        for (i in 0 until clicks) {
            val t = from + (to - from) * (i.toFloat() / clicks) * (0.6f + 0.4f * i / clicks)
            noise(b, t, 0.002f, amp, 0.8f)
        }
    }

    private fun shutterBuf(id: String): ShortArray {
        val b = buf(1.6f)
        when (id) {
            "film35" -> {
                noise(b, 0f, 0.012f, 0.9f, 0.08f); tone(b, 0f, 0.08f, 95f, 60f, 0.7f, 0.03f)
                noise(b, 0.02f, 0.008f, 0.5f, 0.35f); noise(b, 0.06f, 0.006f, 0.4f, 0.4f)
            }
            "rangefinder" -> {
                noise(b, 0f, 0.01f, 0.35f, 0.25f); noise(b, 0.022f, 0.008f, 0.22f, 0.3f)
                ratchet(b, 0.35f, 0.5f, 4, 0.35f)
            }
            "disposable" -> {
                noise(b, 0f, 0.004f, 0.8f, 0.7f); noise(b, 0.03f, 0.005f, 0.6f, 0.6f)
                ratchet(b, 0.4f, 1.0f, 9, 0.5f)
            }
            "instant" -> {
                noise(b, 0f, 0.01f, 0.7f, 0.15f); tone(b, 0f, 0.07f, 110f, 70f, 0.5f, 0.03f)
                noise(b, 0.03f, 0.007f, 0.4f, 0.4f)
                motor(b, 0.25f, 1.2f, 150f, 105f, 0.16f)
            }
            "camcorder" -> {
                tone(b, 0f, 0.07f, 1300f, 1300f, 0.4f); noise(b, 0.09f, 0.006f, 0.4f, 0.3f)
            }
            "digicam" -> {
                noise(b, 0f, 0.003f, 0.4f, 0.6f)
                tone(b, 0.01f, 0.05f, 2093f, 2093f, 0.4f); tone(b, 0.07f, 0.09f, 3136f, 3136f, 0.4f)
            }
            "super8" -> {
                for (i in 0 until 7) noise(b, i / 18f, 0.01f, 0.55f - i * 0.04f, 0.3f)
            }
            else -> { // toy lens
                noise(b, 0f, 0.02f, 0.8f, 0.5f); tone(b, 0f, 0.05f, 420f, 300f, 0.45f, 0.02f)
            }
        }
        return short(b)
    }

    private fun get(k: String, make: () -> ShortArray) = synchronized(cache) { cache.getOrPut(k, make) }

    fun play(data: ShortArray) {
        if (!enabled) return
        exec.execute {
            try {
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(SR).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(data.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                t.write(data, 0, data.size)
                t.play()
                Thread.sleep(data.size * 1000L / SR + 120)
                t.release()
            } catch (e: Exception) {
            }
        }
    }

    fun shutter(id: String) = play(get("sh_$id") { shutterBuf(id) })

    fun tick() = play(get("tick") {
        val b = buf(0.08f); noise(b, 0f, 0.003f, 0.6f, 0.8f); tone(b, 0f, 0.03f, 2200f, 2200f, 0.25f, 0.01f); short(b)
    })

    fun recStart(id: String) = play(get("rs_$id") {
        val b = buf(0.5f)
        when (id) {
            "camcorder" -> { tone(b, 0f, 0.09f, 1000f, 1000f, 0.45f); noise(b, 0.11f, 0.005f, 0.4f, 0.3f) }
            "super8" -> { for (i in 0 until 6) noise(b, i * (0.12f - i * 0.012f), 0.01f, 0.5f, 0.3f) }
            else -> { noise(b, 0f, 0.004f, 0.6f, 0.6f); tone(b, 0.01f, 0.05f, 1500f, 1800f, 0.25f, 0.02f) }
        }
        short(b)
    })

    fun recStop(id: String) = play(get("re_$id") {
        val b = buf(0.6f)
        when (id) {
            "camcorder" -> { tone(b, 0f, 0.08f, 1000f, 1000f, 0.45f); tone(b, 0.14f, 0.08f, 1000f, 1000f, 0.45f) }
            "super8" -> { for (i in 0 until 5) noise(b, i * (0.06f + i * 0.04f), 0.01f, 0.5f - i * 0.06f, 0.3f) }
            else -> { noise(b, 0f, 0.004f, 0.6f, 0.6f); tone(b, 0.01f, 0.05f, 1800f, 1300f, 0.25f, 0.02f) }
        }
        short(b)
    })

    fun filmEnd() = play(get("end") {
        val b = buf(0.7f); ratchet(b, 0f, 0.3f, 3, 0.8f); tone(b, 0.35f, 0.2f, 180f, 120f, 0.4f, 0.1f); short(b)
    })

    fun develop() = play(get("dev") { val b = buf(1.6f); motor(b, 0f, 1.5f, 140f, 100f, 0.16f); short(b) })
}
