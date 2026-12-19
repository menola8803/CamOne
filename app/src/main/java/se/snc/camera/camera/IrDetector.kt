package se.snc.camera.camera

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * Fjärrutlösaren (ren Kotlin, provkörs lokalt): letar i kamerans bildrutor efter en tv-fjärrkontrolls
 * lampa. Kamerorna släpper igenom lite av det infraröda ljuset, och lampan syns då som en liten ljus
 * (ofta lila eller vit) prick som tänds medan knappen trycks och släcks igen. Det som räknas är en liten
 * prick som tänds där det var mörkare förut och släcks inom en knapp sekund på samma ställe. Lampor som
 * lyser hela tiden, lampor som flimrar, reflexer som rör sig och kameran som flyttas räknas inte.
 */

/** Fjärrkontrollens lampa: mitten (0–1 i bildrutans riktning) och storleken (andel av bredden). */
data class IrSpot(val x: Float, val y: Float, val size: Float)

class IrDetector {

    companion object {
        /** Bildrutorna förminskas (största värdet per ruta) till högst så här många bildpunkter i bredd. */
        const val TARGET_WIDTH = 640
        /** Lägsta ljusstyrka (0–255) och hur mycket ljusare än bakgrunden en tänd punkt ska vara. */
        const val MIN_LUMA = 110
        const val MIN_RISE = 45
        /** Den ljusaste punkten i en lampa. */
        const val PEAK_LUMA = 140
        /** Längsta tid lampan får lysa (ms) för att räknas som ett knapptryck. */
        const val MAX_ON_MS = 900L
        /** Hur långt lampan får flytta sig medan den lyser, som andel av bredden. */
        const val MAX_MOVE = 0.04f
        /** Största storlek på lampan, som andel av bredden. */
        const val MAX_SIZE = 0.07f
        /** Hur nära en prick ska vara en tidigare för att vara samma, som andel av bredden. */
        const val MATCH = 0.035f
        /** Ändras fler bildpunkter än så (andel) har kameran flyttats eller ljuset ändrats. */
        const val SCENE_CHANGE = 0.012f
        /** Bildrutor innan bakgrunden är inlärd. */
        const val WARM_FRAMES = 30
        /** En ruta (16 × 16) där det har tänts något i fler än så många av de senaste ca 30 bildrutorna flimrar. */
        const val FLICKER = 5f
        private const val CELL = 16
        private const val MAX_CANDIDATES = 4000
        private const val MAX_CLUSTERS = 32
    }

    private class Cluster(var minX: Int, var maxX: Int, var minY: Int, var maxY: Int) {
        var count = 0
        var peak = 0
        var peakRise = 0
        var sumX = 0L
        var sumY = 0L
        val cx get() = sumX.toFloat() / count
        val cy get() = sumY.toFloat() / count
    }

    private class Track(var x: Float, var y: Float, val firstOn: Long) {
        var lastOn = firstOn
        var minX = x
        var maxX = x
        var minY = y
        var maxY = y
        var size = 0f
        var matched = true
        var steady = false
    }

    private var w = 0
    private var h = 0
    /** Bakgrunden × 16 (fast punkt). */
    private var bg = ShortArray(0)
    private var activity = FloatArray(0)
    private var cellStamp = IntArray(0)
    private var cellsX = 0
    private var cellsY = 0
    private var warm = 0
    private val tracks = ArrayList<Track>()
    private val candidates = IntArray(MAX_CANDIDATES)
    private var pausedUntil = 0L

    /** Där fjärrkontrollen senast sågs (0–1) och när något senast lyste just där (ms). */
    @Volatile var watchX = -1f
        private set
    @Volatile var watchY = -1f
        private set
    @Volatile var watchSeenMs = 0L
        private set

    /** För loggen: antal bildrutor, tända punkter i den senaste, gånger kameran rört sig. */
    var frames = 0L
        private set
    var lastCandidates = 0
        private set
    var sceneChanges = 0
        private set

    fun reset() {
        w = 0
        h = 0
        tracks.clear()
        warm = 0
    }

    /** Inga knapptryck räknas förrän [untilMs] (under nedräkningen och en stund efter bilden). */
    fun pause(untilMs: Long) {
        pausedUntil = untilMs
        tracks.clear()
    }

    /**
     * Tar emot en bildruta: ljusstyrkan rad för rad, [width] × [height] (helst förminskad till
     * [TARGET_WIDTH]). Ger lampan när den har tänts och släckts (ett knapptryck), annars null.
     */
    fun feed(luma: ByteArray, width: Int, height: Int, timeMs: Long): IrSpot? {
        frames++
        val n = width * height
        if (width != w || height != h || bg.size != n) {
            w = width
            h = height
            bg = ShortArray(n) { i -> ((luma[i].toInt() and 0xFF) shl 4).toShort() }
            cellsX = (width + CELL - 1) / CELL
            cellsY = (height + CELL - 1) / CELL
            activity = FloatArray(cellsX * cellsY)
            cellStamp = IntArray(cellsX * cellsY) { -1 }
            tracks.clear()
            warm = 1
            return null
        }
        // 1. Jämför med bakgrunden och lär in den (tända punkter lärs in långsamt)
        var count = 0
        var changed = 0
        val riseQ = MIN_RISE shl 4
        for (i in 0 until n) {
            val l = luma[i].toInt() and 0xFF
            val b = bg[i].toInt()
            val d = (l shl 4) - b
            if (d >= 480 || d <= -480) changed++
            if (l >= MIN_LUMA && d >= riseQ) {
                if (count < MAX_CANDIDATES) candidates[count] = i
                count++
                bg[i] = (b + (d shr 6)).toShort()
            } else {
                bg[i] = (b + (d shr 3)).toShort()
            }
        }
        lastCandidates = count
        // 2. Rutor där det tänts något nyss (flimmer): räknat före den här bildrutan, högst en gång per bildruta
        val before = activity.copyOf()
        for (c in activity.indices) activity[c] *= 0.97f
        val stored = min(count, MAX_CANDIDATES)
        val stamp = frames.toInt()
        for (k in 0 until stored) {
            val i = candidates[k]
            val cell = (i / width / CELL) * cellsX + (i % width) / CELL
            if (cellStamp[cell] != stamp) {
                cellStamp[cell] = stamp
                activity[cell] += 1f
            }
        }
        if (warm < WARM_FRAMES) {
            warm++
            return null
        }
        // 3. Kameran flyttades eller ljuset ändrades: börja om med den nya bilden som bakgrund
        if (changed > SCENE_CHANGE * n || count > MAX_CANDIDATES) {
            sceneChanges++
            for (i in 0 until n) bg[i] = ((luma[i].toInt() and 0xFF) shl 4).toShort()
            tracks.clear()
            warm = WARM_FRAMES - 6
            return null
        }
        // 4. Tända punkter som ligger nära varandra blir en prick
        val clusters = ArrayList<Cluster>()
        val r = max(2, (MATCH * width).toInt())
        for (k in 0 until stored) {
            val i = candidates[k]
            val x = i % width
            val y = i / width
            var c: Cluster? = null
            for (cl in clusters) {
                if (x >= cl.minX - r && x <= cl.maxX + r && y >= cl.minY - r && y <= cl.maxY + r) {
                    c = cl
                    break
                }
            }
            if (c == null) {
                if (clusters.size >= MAX_CLUSTERS) continue
                c = Cluster(x, x, y, y).also { clusters += it }
            }
            c.minX = min(c.minX, x)
            c.maxX = max(c.maxX, x)
            c.minY = min(c.minY, y)
            c.maxY = max(c.maxY, y)
            c.count++
            c.sumX += x
            c.sumY += y
            val l = luma[i].toInt() and 0xFF
            c.peak = max(c.peak, l)
            c.peakRise = max(c.peakRise, l - (bg[i].toInt() shr 4))
        }
        val maxExtent = MAX_SIZE * width
        // En prick: liten, ljus nog, och mer än en bildpunkt om den inte sticker ut mycket
        val spots = clusters.filter { c ->
            val ew = c.maxX - c.minX + 1
            val eh = c.maxY - c.minY + 1
            ew <= maxExtent && eh <= maxExtent && c.peak >= PEAK_LUMA &&
                (c.count >= 2 || c.peak >= 200 || c.peakRise >= 90)
        }
        // Rutor där det tänts ofta nyss flimrar (en lampa i bild, en skärm): sådana prickar räknas aldrig
        fun flickers(c: Cluster): Boolean {
            val cell = (c.cy.toInt() / CELL) * cellsX + c.cx.toInt() / CELL
            return before.getOrElse(cell) { 0f } > FLICKER
        }
        // 5. Lyser det där fjärrkontrollen senast sågs? (lampan kan synas i bilden)
        if (watchX >= 0f) {
            val wx = watchX * width
            val wy = watchY * height
            if (spots.any { abs(it.cx - wx) <= 2 * r && abs(it.cy - wy) <= 2 * r }) watchSeenMs = timeMs
        }
        if (timeMs < pausedUntil) {
            tracks.clear()
            return null
        }
        // 6. Följ prickarna mellan bildrutorna; en prick som släcks efter en kort stund är ett knapptryck
        // En prick som dyker upp nära en som just släcktes är samma (en reflex som rör sig, till exempel)
        for (t in tracks) t.matched = false
        val reach = 4f * r
        for (c in spots) {
            val cx = c.cx
            val cy = c.cy
            val t = tracks.filter { !it.matched && abs(it.x - cx) <= reach && abs(it.y - cy) <= reach }
                .minByOrNull { abs(it.x - cx) + abs(it.y - cy) }
            val size = max(c.maxX - c.minX + 1, c.maxY - c.minY + 1).toFloat()
            if (t != null) {
                t.matched = true
                t.x = cx
                t.y = cy
                t.lastOn = timeMs
                t.minX = min(t.minX, cx)
                t.maxX = max(t.maxX, cx)
                t.minY = min(t.minY, cy)
                t.maxY = max(t.maxY, cy)
                t.size = max(t.size, size)
                if (timeMs - t.firstOn > MAX_ON_MS || flickers(c)) t.steady = true
            } else if (tracks.size < MAX_CLUSTERS && !flickers(c)) {
                tracks += Track(cx, cy, timeMs).also { it.size = size }
            }
        }
        var found: IrSpot? = null
        val it = tracks.iterator()
        while (it.hasNext()) {
            val t = it.next()
            if (t.matched) continue
            it.remove()
            val moved = max(t.maxX - t.minX, t.maxY - t.minY) / width
            if (!t.steady && t.lastOn - t.firstOn <= MAX_ON_MS && moved <= MAX_MOVE && found == null) {
                found = IrSpot(t.x / width, t.y / height, t.size / width)
            }
        }
        if (found != null) {
            tracks.clear()
            watchX = found.x
            watchY = found.y
            watchSeenMs = timeMs
        }
        return found
    }
}

/**
 * Förminskar en bildrutas ljusstyrka (Y-planet: [rowStride] byte per rad, [pixelStride] mellan punkterna)
 * med faktorn [factor]: varje ny punkt är den ljusaste i sin ruta, så att en liten lampa inte försvinner.
 */
fun maxPoolLuma(src: ByteArray, rowStride: Int, pixelStride: Int, width: Int, height: Int, factor: Int, out: ByteArray): Boolean {
    val ow = width / factor
    val oh = height / factor
    if (ow <= 0 || oh <= 0 || out.size < ow * oh) return false
    for (oy in 0 until oh) {
        val y0 = oy * factor
        for (ox in 0 until ow) {
            val x0 = ox * factor
            var m = 0
            for (dy in 0 until factor) {
                var p = (y0 + dy) * rowStride + x0 * pixelStride
                for (dx in 0 until factor) {
                    if (p < src.size) {
                        val v = src[p].toInt() and 0xFF
                        if (v > m) m = v
                    }
                    p += pixelStride
                }
            }
            out[oy * ow + ox] = m.toByte()
        }
    }
    return true
}

/** Faktorn som förminskar [width] till högst [IrDetector.TARGET_WIDTH]. */
fun irPoolFactor(width: Int): Int = max(1, (width + IrDetector.TARGET_WIDTH - 1) / IrDetector.TARGET_WIDTH)
