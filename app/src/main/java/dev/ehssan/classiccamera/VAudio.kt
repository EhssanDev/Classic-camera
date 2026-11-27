package dev.ehssan.classiccamera

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.net.Uri
import java.io.File
import java.nio.ByteBuffer
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.tanh

/** How a camera's microphone sounds: sample rate (44100 / k), filters, noise and bit depth. */
class AudioP(val k: Int, val lp: Float, val hp: Float, val hiss: Float, val bits: Int, val drive: Float, val bitrate: Int)

private class Frame(val data: ByteArray, val pts: Long, val flags: Int)

object VAudio {
    const val AUTO = 0
    const val NORMAL = 1
    const val OFF = 2

    private val normal = AudioP(1, 20000f, 40f, 0f, 16, 0f, 96000)

    fun profile(look: Look, mode: Int): AudioP? = when (mode) {
        OFF -> null
        NORMAL -> normal
        else -> when (look.id) {
            "camcorder" -> AudioP(4, 4200f, 150f, 0.012f, 12, 1.8f, 32000)
            "digicam" -> AudioP(6, 3000f, 220f, 0.010f, 10, 1.5f, 24000)
            "super8" -> AudioP(5, 3400f, 180f, 0.020f, 11, 1.6f, 24000)
            "instant" -> AudioP(2, 7000f, 100f, 0.006f, 13, 1.2f, 48000)
            "disposable" -> AudioP(3, 5200f, 160f, 0.012f, 12, 1.5f, 32000)
            "toy" -> AudioP(3, 5000f, 170f, 0.012f, 12, 1.5f, 32000)
            "rangefinder" -> AudioP(2, 8000f, 90f, 0.006f, 13, 1.2f, 48000)
            else -> AudioP(2, 9000f, 80f, 0.004f, 14, 1.1f, 64000)
        }
    }

    fun describe(mode: Int) = when (mode) {
        OFF -> "بدون صوت"
        NORMAL -> "عادي"
        else -> "كلاسيكي"
    }
}

/** Records the microphone, degrades it like an old camera, and encodes it to AAC. */
class AudioRec(private val p: AudioP) {
    private val src = 44100
    private val frames = ArrayList<Frame>()
    private var fmt: MediaFormat? = null
    @Volatile private var running = false
    private var thread: Thread? = null
    private val rnd = Random(5)

    @Suppress("MissingPermission")
    fun start() {
        running = true
        thread = Thread {
            val min = AudioRecord.getMinBufferSize(src, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(MediaRecorder.AudioSource.MIC, src, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 8192) * 2)
            val rate = src / p.k
            val f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1)
            f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            f.setInteger(MediaFormat.KEY_BIT_RATE, p.bitrate)
            f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            rec.startRecording()

            val aLp = (1.0 - exp(-2.0 * PI * p.lp / src)).toFloat()
            val aHp = exp(-2.0 * PI * p.hp / src).toFloat()
            var l1 = 0f
            var l2 = 0f
            var hy = 0f
            var hx = 0f
            val levels = Math.pow(2.0, (p.bits - 1).toDouble()).toFloat()
            val norm = if (p.drive > 0f) tanh(p.drive) else 1f
            var total = 0L
            var n = 0
            val raw = ShortArray(2048)
            val info = MediaCodec.BufferInfo()

            fun drain(eos: Boolean) {
                while (true) {
                    val i = codec.dequeueOutputBuffer(info, if (eos) 10000 else 0)
                    if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        fmt = codec.outputFormat
                    } else if (i >= 0) {
                        val ob = codec.getOutputBuffer(i)!!
                        if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            val d = ByteArray(info.size)
                            ob.position(info.offset)
                            ob.get(d, 0, info.size)
                            synchronized(frames) { frames.add(Frame(d, info.presentationTimeUs, info.flags)) }
                        }
                        codec.releaseOutputBuffer(i, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                    } else if (i == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!eos) return
                    }
                }
            }

            fun feed(pcm: ShortArray, cnt: Int, last: Boolean) {
                var off = 0
                while (off < cnt || last) {
                    val ii = codec.dequeueInputBuffer(10000)
                    if (ii < 0) {
                        drain(false)
                        continue
                    }
                    val ib: ByteBuffer = codec.getInputBuffer(ii)!!
                    ib.clear()
                    val take = minOf(cnt - off, ib.capacity() / 2)
                    for (j in 0 until take) ib.putShort(pcm[off + j])
                    val pts = (total) * 1_000_000L / rate
                    total += take
                    off += take
                    if (last && off >= cnt) {
                        codec.queueInputBuffer(ii, 0, take * 2, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        return
                    }
                    codec.queueInputBuffer(ii, 0, take * 2, pts, 0)
                    drain(false)
                }
            }

            val out = ShortArray(raw.size / p.k + 2)
            while (running) {
                val r = rec.read(raw, 0, raw.size)
                if (r <= 0) continue
                var oc = 0
                for (i in 0 until r) {
                    var x = raw[i] / 32768f
                    // band-limit
                    hy = aHp * (hy + x - hx)
                    hx = x
                    x = hy
                    l1 += (x - l1) * aLp
                    l2 += (l1 - l2) * aLp
                    x = l2
                    if (n++ % p.k != 0) continue
                    if (p.drive > 0f) x = tanh(x * p.drive) / norm
                    x += (rnd.nextFloat() - 0.5f) * 2f * p.hiss
                    if (p.bits < 16) x = (x * levels).roundToInt() / levels
                    out[oc++] = (x * 32767f).toInt().coerceIn(-32767, 32767).toShort()
                }
                feed(out, oc, false)
            }
            rec.stop()
            rec.release()
            feed(ShortArray(0), 0, true)
            drain(true)
            codec.stop()
            codec.release()
        }
        thread!!.start()
    }

    /** Stops recording and waits until the encoded audio is ready. */
    fun stop() {
        running = false
        try {
            thread?.join(4000)
        } catch (e: Exception) {
        }
    }

    /** Replaces the silent video at [uri] with a copy that carries this audio. Returns true on success. */
    fun mux(ctx: Context, uri: Uri): Boolean {
        val f = fmt ?: return false
        val list = synchronized(frames) { ArrayList(frames) }
        if (list.isEmpty()) return false
        val tmp = File(ctx.cacheDir, "mux_${System.currentTimeMillis()}.mp4")
        try {
            val ex = MediaExtractor()
            ex.setDataSource(ctx, uri, null)
            var vi = -1
            for (i in 0 until ex.trackCount) {
                if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                    vi = i
                    break
                }
            }
            if (vi < 0) return false
            ex.selectTrack(vi)
            val mr = MediaMetadataRetriever()
            mr.setDataSource(ctx, uri)
            val rot = mr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            mr.release()
            val mux = MediaMuxer(tmp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val vt = mux.addTrack(ex.getTrackFormat(vi))
            val at = mux.addTrack(f)
            mux.setOrientationHint(rot)
            mux.start()
            val bb = ByteBuffer.allocate(2 * 1024 * 1024)
            val bi = MediaCodec.BufferInfo()
            while (true) {
                bi.size = ex.readSampleData(bb, 0)
                if (bi.size < 0) break
                bi.offset = 0
                bi.presentationTimeUs = ex.sampleTime
                bi.flags = if ((ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                mux.writeSampleData(vt, bb, bi)
                ex.advance()
            }
            ex.release()
            for (fr in list) {
                val b = ByteBuffer.wrap(fr.data)
                bi.set(0, fr.data.size, fr.pts, fr.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
                mux.writeSampleData(at, b, bi)
            }
            mux.stop()
            mux.release()
            ctx.contentResolver.openOutputStream(uri, "wt")!!.use { o -> tmp.inputStream().use { it.copyTo(o) } }
            return true
        } catch (e: Exception) {
            return false
        } finally {
            tmp.delete()
        }
    }
}
