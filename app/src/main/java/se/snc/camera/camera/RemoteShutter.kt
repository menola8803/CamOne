package se.snc.camera.camera

import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy

/*
 * Fjärrutlösaren (läget Fjärr i självutlösarknappen): kamerans bildrutor går till [IrDetector], som säger
 * till när en tv-fjärrkontrolls lampa har blinkat. Ljuden (tick och slutarljud) väljs i inställningarna
 * (CustomSounds, MediaActionSound).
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
