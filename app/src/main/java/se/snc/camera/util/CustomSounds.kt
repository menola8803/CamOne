package se.snc.camera.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * Egna ljud (slutarljud och tick före en fjärrbild): en ljudfil som användaren väljer avkodas en gång
 * (alla format Android kan spela: MP3, M4A/AAC, OGG, Opus, WAV, FLAC, AMR, 3GP), görs mono, tystnad i
 * början och slutet klipps bort och högst 2 sekunder sparas som WAV i appens egna filer. Ljuden spelas
 * som systemljud, så Stör ej och tyst läge stänger av dem som telefonens egna kameraljud.
 */

private const val TAG = "SncCamera"

object CustomSounds {
    const val SHUTTER = "shutter"
    const val TICK = "tick"

    private const val MAX_MS = 2000
    /** Längst så här mycket av filen avkodas (lång tystnad i början, långa filer). */
    private const val DECODE_MS = 12_000

    fun file(context: Context, kind: String) = File(File(context.filesDir, "sounds"), "$kind.wav")

    /** Det sparade ljudet: filens namn och längd (ms). */
    data class Imported(val name: String, val durationMs: Int)

    /** Läser ljudfilen [uri] och sparar den som ljudet [kind]. Kastar IOException om det inte går. */
    fun import(context: Context, uri: Uri, kind: String): Imported {
        val name = displayName(context, uri)
        val (pcm, rate) = decode(context, uri)
        val clip = trim(pcm, rate)
        if (clip.isEmpty()) throw IOException("Filen är tyst")
        val f = file(context, kind)
        f.parentFile?.mkdirs()
        writeWav(f, clip, rate)
        val ms = (clip.size * 1000L / rate).toInt()
        Log.i(TAG, "Ljud: $kind från \"$name\" – ${pcm.size * 1000L / rate} ms avkodat, $ms ms sparat ($rate Hz)")
        return Imported(name, ms)
    }

    private fun displayName(context: Context, uri: Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "ljud"

    /** Avkodar till mono 16 bit. */
    private fun decode(context: Context, uri: Uri): Pair<ShortArray, Int> {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(context, uri, null)
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("Ingen ljudström i filen")
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: throw IOException("Okänt format")
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            val c = MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(format, null, null, 0)
            c.start()
            var out = ShortArray(rate * 2)
            var count = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var guard = 0
            while (!outputDone && guard++ < 200_000) {
                if (!inputDone) {
                    val ii = c.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = c.getInputBuffer(ii) ?: throw IOException("Avkodaren saknar indata")
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = c.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (f.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = f.getInteger(MediaFormat.KEY_PCM_ENCODING)
                } else if (oi >= 0) {
                    val buf = c.getOutputBuffer(oi)
                    if (buf != null && info.size > 0) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        val b = buf.slice().order(ByteOrder.LITTLE_ENDIAN)
                        val ch = max(1, channels)
                        val frames = when (encoding) {
                            AudioFormat.ENCODING_PCM_FLOAT -> b.remaining() / 4 / ch
                            else -> b.remaining() / 2 / ch
                        }
                        if (count + frames > out.size) out = out.copyOf(max(out.size * 2, count + frames))
                        for (fr in 0 until frames) {
                            var sum = 0f
                            for (k in 0 until ch) {
                                sum += if (encoding == AudioFormat.ENCODING_PCM_FLOAT) b.getFloat() * 32767f else b.getShort().toFloat()
                            }
                            out[count++] = (sum / ch).toInt().coerceIn(-32768, 32767).toShort()
                        }
                    }
                    c.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    if (count >= rate.toLong() * DECODE_MS / 1000) outputDone = true
                }
            }
            if (count == 0) throw IOException("Inget ljud i filen")
            return out.copyOf(count) to rate
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            throw IOException("Filen kunde inte läsas: ${e.message}", e)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            ex.release()
        }
    }

    /** Tystnad bort i början och slutet, högst 2 s, mjukt slut och lagom starkt. */
    fun trim(pcm: ShortArray, rate: Int): ShortArray {
        if (pcm.isEmpty()) return pcm
        var peak = 0
        for (v in pcm) peak = max(peak, abs(v.toInt()))
        if (peak < 100) return ShortArray(0)
        val start = max(0, pcm.indexOfFirst { abs(it.toInt()) >= peak * 0.06 } - rate * 5 / 1000)
        val endHit = pcm.indexOfLast { abs(it.toInt()) >= peak * 0.03 }
        var end = min(pcm.size, endHit + rate * 20 / 1000)
        val cut = end - start > rate * MAX_MS / 1000
        if (cut) end = start + rate * MAX_MS / 1000
        val gain = if (peak < 29_000) 29_000f / peak else 1f
        val fade = rate * 15 / 1000
        val n = end - start
        return ShortArray(n) { i ->
            val env = if (cut && i >= n - fade) (n - i).toFloat() / fade else 1f
            (pcm[start + i] * gain * env).toInt().coerceIn(-32768, 32767).toShort()
        }
    }

    private fun writeWav(f: File, pcm: ShortArray, rate: Int) {
        val data = ByteBuffer.allocate(pcm.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (v in pcm) data.putShort(v)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size * 2); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2)
            putShort(2); putShort(16)
            put("data".toByteArray()); putInt(pcm.size * 2)
        }
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeBytes(header.array() + data.array())
        if (!tmp.renameTo(f)) {
            f.delete()
            tmp.renameTo(f)
        }
    }

    /** Läser en WAV som [writeWav] skrev: (ljud, samplingsfrekvens). */
    fun readWav(f: File): Pair<ShortArray, Int>? = runCatching {
        RandomAccessFile(f, "r").use { r ->
            val head = ByteArray(44)
            r.readFully(head)
            val h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
            val rate = h.getInt(24)
            val size = h.getInt(40)
            val bytes = ByteArray(size)
            r.readFully(bytes)
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            ShortArray(size / 2) { b.getShort() } to rate
        }
    }.getOrNull()
}

/** Spelar de egna ljuden (laddas om när filen ändrats). */
class CustomSoundPlayer(private val context: Context) {
    private class Loaded(val stamp: Long, val track: AudioTrack)

    private val loaded = HashMap<String, Loaded>()

    /** Spelar ljudet [kind]; false om det inte finns eller inte går att spela. */
    @Synchronized
    fun play(kind: String): Boolean {
        val f = CustomSounds.file(context, kind)
        if (!f.exists()) return false
        val stamp = f.lastModified() + f.length()
        var l = loaded[kind]
        if (l == null || l.stamp != stamp) {
            l?.let { runCatching { it.track.release() } }
            loaded.remove(kind)
            val t = load(f) ?: return false
            l = Loaded(stamp, t)
            loaded[kind] = l
        }
        return runCatching {
            val t = l.track
            if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop()
            t.reloadStaticData()
            t.play()
            true
        }.onFailure { Log.w(TAG, "Ljud: $kind kunde inte spelas: $it") }.getOrDefault(false)
    }

    @Synchronized
    fun release() {
        for (l in loaded.values) runCatching { l.track.release() }
        loaded.clear()
    }

    private fun load(f: File): AudioTrack? {
        val (pcm, rate) = CustomSounds.readWav(f) ?: return null
        if (pcm.isEmpty()) return null
        return runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
                .also { it.write(pcm, 0, pcm.size) }
        }.onFailure { Log.w(TAG, "Ljud: ${f.name} kunde inte förberedas: $it") }.getOrNull()
    }
}
