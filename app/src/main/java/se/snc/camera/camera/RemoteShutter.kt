package se.snc.camera.camera

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/*
 * Fjärrutlösaren (läget Fjärr i självutlösarknappen): kamerans bildrutor går till [IrDetector], som säger
 * till när en tv-fjärrkontrolls lampa har blinkat. Ljuden är som på en gammal kamera – ett tick för varje
 * blink och ett mekaniskt slutarljud – och görs här i appen (inga ljudfiler).
 */

private const val TAG = "SncCamera"

/** Tar emot bildrutor (Y-planet) och ger fjärrkontrollens lampa i den stående helbilden (0–1). */
class RemoteFeed(private val onSpot: (IrSpot) -> Unit) {
    val detector = IrDetector()

    /** Lyssnar (av under nedräkningen och medan bilden tas). */
    @Volatile var enabled = false

    /** Kamerans vridning till stående (CameraInfo.sensorRotationDegrees). */
    @Volatile var sensorDegrees = 90

    private var bytes = ByteArray(0)
    private var pooled = ByteArray(0)
    private var counter = 0L
    @Volatile private var logged = false

    /** Läser bildrutan utan att stänga den. */
    fun feed(image: ImageProxy) {
        if (!enabled) return
        try {
            val w = image.width
            val h = image.height
            // Stora bildrutor (natt, HDR: hela sensorn) varannan gång – det räcker för ett knapptryck
            if (w > 2 * IrDetector.TARGET_WIDTH && counter++ % 2 == 1L) return
            val plane = image.planes[0]
            val buf = plane.buffer
            buf.rewind()
            val size = buf.remaining()
            if (bytes.size < size) bytes = ByteArray(size)
            buf.get(bytes, 0, size)
            buf.rewind()
            val f = irPoolFactor(w)
            val ow = w / f
            val oh = h / f
            if (pooled.size != ow * oh) pooled = ByteArray(ow * oh)
            if (!maxPoolLuma(bytes, plane.rowStride, plane.pixelStride, w, h, f, pooled)) return
            if (!logged) {
                logged = true
                Log.i(TAG, "Fjärr: första bildrutan ${w}x$h → ${ow}x$oh, vridning $sensorDegrees°")
            }
            val spot = detector.feed(pooled, ow, oh, SystemClock.elapsedRealtime()) ?: return
            val (ux, uy) = RemoteMath.bufferToUpright(spot.x, spot.y, sensorDegrees)
            Log.i(
                TAG,
                "Fjärr: lampan blinkade vid ${"%.2f".format(java.util.Locale.ROOT, ux)}, ${"%.2f".format(java.util.Locale.ROOT, uy)} " +
                    "(storlek ${"%.3f".format(java.util.Locale.ROOT, spot.size)}, ${detector.frames} bildrutor)"
            )
            onSpot(IrSpot(ux, uy, spot.size))
        } catch (t: Throwable) {
            Log.w(TAG, "Fjärr: bildrutan kunde inte läsas: $t", t)
        }
    }

    /** Analysator som bara lyssnar efter fjärrkontrollen. */
    val analyzer = ImageAnalysis.Analyzer { image ->
        try {
            feed(image)
        } finally {
            image.close()
        }
    }

    fun restart() {
        detector.reset()
        logged = false
    }
}

/** Ljuden: tick (ett blink) och ett mekaniskt slutarljud (bilden tas). */
class RemoteSounds {
    private val rate = 44_100
    private val tickPcm by lazy { synth(0.05f) { t, n -> tick(t, n) } }
    private val shutterPcm by lazy { synth(0.32f) { t, n -> shutter(t, n) } }
    private var tickTrack: AudioTrack? = null
    private var shutterTrack: AudioTrack? = null

    fun tick() = play(tickTrack ?: track(tickPcm).also { tickTrack = it })

    fun shutter() = play(shutterTrack ?: track(shutterPcm).also { shutterTrack = it })

    fun release() {
        runCatching { tickTrack?.release() }
        runCatching { shutterTrack?.release() }
        tickTrack = null
        shutterTrack = null
    }

    private fun play(t: AudioTrack?) {
        if (t == null) return
        runCatching {
            if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop()
            t.reloadStaticData()
            t.play()
        }.onFailure { Log.w(TAG, "Fjärr: ljudet kunde inte spelas: $it") }
    }

    private fun track(pcm: ShortArray): AudioTrack? = runCatching {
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
    }.onFailure { Log.w(TAG, "Fjärr: ljudet kunde inte förberedas: $it") }.getOrNull()

    private fun synth(seconds: Float, f: (Float, Float) -> Float): ShortArray {
        val n = (seconds * rate).toInt()
        val rnd = Random(7)
        val raw = FloatArray(n) { i -> f(i.toFloat() / rate, (rnd.nextFloat() * 2f - 1f)) }
        val peak = raw.maxOf { abs(it) }.coerceAtLeast(1e-6f)
        // Mjuk ände så att det inte knäpper
        val fade = (0.004f * rate).toInt()
        return ShortArray(n) { i ->
            val env = if (i >= n - fade) (n - i).toFloat() / fade else 1f
            (raw[i] / peak * 0.85f * env * 32767f).toInt().toShort()
        }
    }

    /** Ett kort mekaniskt tick: ett knäpp och en liten metallisk klang. */
    private fun tick(t: Float, noise: Float): Float =
        noise * exp(-t / 0.0012f) * 0.6f +
            sin(2 * PI * 3200 * t).toFloat() * exp(-t / 0.004f) * 0.5f +
            sin(2 * PI * 1300 * t).toFloat() * exp(-t / 0.009f) * 0.3f

    /** Slutaren: spegeln slår upp (dovt), ridån stängs (klick) och lite skrammel efteråt. */
    private fun shutter(t: Float, noise: Float): Float {
        var v = noise * exp(-t / 0.004f) * 0.9f +
            sin(2 * PI * 120 * t).toFloat() * exp(-t / 0.03f) * 0.6f +
            sin(2 * PI * 900 * t).toFloat() * exp(-t / 0.012f) * 0.3f
        val t1 = t - 0.075f
        if (t1 >= 0f) {
            v += noise * exp(-t1 / 0.003f) * 0.75f +
                sin(2 * PI * 2100 * t1).toFloat() * exp(-t1 / 0.01f) * 0.35f +
                sin(2 * PI * 160 * t1).toFloat() * exp(-t1 / 0.025f) * 0.45f
        }
        val t2 = t - 0.13f
        if (t2 >= 0f) v += noise * exp(-t2 / 0.002f) * 0.25f
        return v
    }
}
