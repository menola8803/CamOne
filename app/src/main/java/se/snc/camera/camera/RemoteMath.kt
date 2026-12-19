package se.snc.camera.camera

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/*
 * Ren matematik för fjärrutlösaren (provkörs lokalt): bildrutan (rutan som bestämmer vad som kommer med
 * i bilden), vägen från kamerans bildruta till sökaren och från sökaren till det sparade fotot.
 *
 * Koordinater är 0–1. "Sökaren" är den stående bild man ser på skärmen (frontkameran spegelvänd).
 * "Helbilden" är kamerans hela 4:3-bild vriden stående, som kameran ser den (aldrig spegelvänd).
 */

/** Bildrutan i sökaren: mitten och storleken (andel av sökarens bredd och höjd, samma form som bilden). */
data class RemoteFrame(val cx: Float = 0.5f, val cy: Float = 0.5f, val scale: Float = 0.75f) {
    val left get() = cx - scale / 2f
    val top get() = cy - scale / 2f
    val right get() = cx + scale / 2f
    val bottom get() = cy + scale / 2f

    /** Flyttad [dx], [dy] (andel av sökaren), alltid helt inne i sökaren. */
    fun moved(dx: Float, dy: Float): RemoteFrame = copy(cx = cx + dx, cy = cy + dy).clamped()

    /** Större eller mindre med faktorn [f], kring samma mitt. */
    fun scaled(f: Float): RemoteFrame = copy(scale = (scale * f).coerceIn(MIN_SCALE, 1f)).clamped()

    fun clamped(): RemoteFrame {
        val s = scale.coerceIn(MIN_SCALE, 1f)
        val h = s / 2f
        return RemoteFrame(cx.coerceIn(h, 1f - h), cy.coerceIn(h, 1f - h), s)
    }

    companion object {
        const val MIN_SCALE = 0.2f
    }
}

/** En rektangel 0–1. */
data class NRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

object RemoteMath {

    /**
     * En punkt i kamerans bildruta (0–1, bufferns riktning) vriden stående: bufferten vrids
     * [sensorDegrees] medurs för att bli upprätt.
     */
    fun bufferToUpright(x: Float, y: Float, sensorDegrees: Int): Pair<Float, Float> =
        when (((sensorDegrees % 360) + 360) % 360) {
            90 -> (1f - y) to x
            180 -> (1f - x) to (1f - y)
            270 -> y to (1f - x)
            else -> x to y
        }

    /**
     * Hur stor del av den stående 4:3-bilden (3 bred, 4 hög) som syns i en sökare med formen
     * [viewRatio] (bredd/höjd): (andel av bredden, andel av höjden). Sökaren fyller ut och beskär på mitten.
     */
    fun visibleFraction(viewRatio: Float): Pair<Float, Float> {
        val full = 3f / 4f
        return if (viewRatio < full) (viewRatio / full) to 1f else 1f to (full / viewRatio)
    }

    /** En punkt i helbilden till sökaren (null om den ligger utanför det som syns). */
    fun fullToView(x: Float, y: Float, viewRatio: Float, mirrored: Boolean): Pair<Float, Float>? {
        val (fw, fh) = visibleFraction(viewRatio)
        val mx = if (mirrored) 1f - x else x
        val vx = (mx - (1f - fw) / 2f) / fw
        val vy = (y - (1f - fh) / 2f) / fh
        return if (vx in 0f..1f && vy in 0f..1f) vx to vy else null
    }

    /**
     * En punkt i sökaren till det sparade fotot. [rotation] är telefonens vridning (Surface.ROTATION_0–270
     * som 0–3); [flipX] när fotot inte är spegelvänt som sökaren (frontkameran utan Spegla framkameran).
     */
    fun viewToPhoto(x: Float, y: Float, rotation: Int, flipX: Boolean): Pair<Float, Float> {
        val vx = if (flipX) 1f - x else x
        return when (rotation and 3) {
            1 -> y to (1f - vx)        // vriden moturs (överkanten åt vänster)
            2 -> (1f - vx) to (1f - y) // upp och ned
            3 -> (1f - y) to vx        // vriden medurs (överkanten åt höger)
            else -> vx to y
        }
    }

    /** Bildrutan i fotot (0–1) när telefonen hölls med vridningen [rotation]. */
    fun frameInPhoto(frame: RemoteFrame, rotation: Int, flipX: Boolean): NRect {
        val (ax, ay) = viewToPhoto(frame.left, frame.top, rotation, flipX)
        val (bx, by) = viewToPhoto(frame.right, frame.bottom, rotation, flipX)
        return NRect(min(ax, bx).coerceIn(0f, 1f), min(ay, by).coerceIn(0f, 1f), max(ax, bx).coerceIn(0f, 1f), max(ay, by).coerceIn(0f, 1f))
    }

    /** Bildpunkter i ett foto [w] × [h] beskuret till formen [longOverShort] (lång sida / kort sida). */
    fun croppedPixels(w: Int, h: Int, longOverShort: Float): Long {
        val long = max(w, h).toFloat()
        val short = min(w, h).toFloat()
        if (long <= 0f || longOverShort <= 0f) return 0L
        val current = long / short
        return if (current < longOverShort) (long * (long / longOverShort)).roundToLong()
        else (short * longOverShort * short).roundToLong()
    }

    /** Megapixlar i bildrutan: hela fotots bildpunkter × rutans andel i kvadrat, en decimal. */
    fun frameMegapixels(photoPixels: Long, frame: RemoteFrame): Float =
        Math.round(photoPixels * frame.scale * frame.scale / 100_000.0).toFloat() / 10f
}
