package se.snc.camera.camera

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/*
 * Tar bort fjärrkontrollens lampa ur ett foto (ren Kotlin, provkörs lokalt). Fjärrutlösaren vet var
 * lampan satt. Syns en liten ljus prick just där (ljusare än omgivningen, inte grön), fylls den och
 * skenet runt den i från kanten och inåt med omgivningens färger, med lite brus så att det inte syns
 * som en slät fläck. Hittas ingen sådan prick lämnas bilden orörd.
 */
object IrInpaint {

    /**
     * Letar efter lampan kring ([cx], [cy]) (bildpunkter) inom radien [searchR] i [px] (ARGB, [w] × [h])
     * och fyller i den. Ger antalet bildpunkter som ändrades (0 = ingen lampa hittades).
     */
    fun remove(px: IntArray, w: Int, h: Int, cx: Float, cy: Float, searchR: Float, seed: Int = 1): Int {
        val r = searchR.coerceAtLeast(4f)
        val x0 = max(0, (cx - r).toInt())
        val y0 = max(0, (cy - r).toInt())
        val x1 = min(w - 1, (cx + r).toInt())
        val y1 = min(h - 1, (cy + r).toInt())
        val ww = x1 - x0 + 1
        val wh = y1 - y0 + 1
        if (ww < 5 || wh < 5) return 0
        val luma = IntArray(ww * wh)
        for (y in 0 until wh) for (x in 0 until ww) {
            val c = px[(y0 + y) * w + x0 + x]
            luma[y * ww + x] = ((c shr 16 and 0xFF) * 77 + (c shr 8 and 0xFF) * 150 + (c and 0xFF) * 29) shr 8
        }
        // Omgivningen: ringen ytterst i fönstret (median och spridning)
        val ring = ArrayList<Int>()
        val inner = r * 0.75f
        for (y in 0 until wh) for (x in 0 until ww) {
            val d = dist(x0 + x - cx, y0 + y - cy)
            if (d in inner..r) ring += luma[y * ww + x]
        }
        if (ring.size < 12) return 0
        ring.sort()
        val median = ring[ring.size / 2]
        val mad = ring.map { abs(it - median) }.sorted()[ring.size / 2]
        val threshold = max(median + max(40, 4 * mad), 120)
        // Lampan: ljusa punkter som inte är gröna (IR syns lila eller vitt), sammanhängande med den
        // ljusaste nära mitten
        fun lamp(i: Int): Boolean {
            if (luma[i] < threshold) return false
            val c = px[(y0 + i / ww) * w + x0 + i % ww]
            val rr = c shr 16 and 0xFF
            val g = c shr 8 and 0xFF
            val b = c and 0xFF
            return g <= max(rr, b) + 12
        }
        var seedIdx = -1
        var best = -1
        val near = r * 0.6f
        for (y in 0 until wh) for (x in 0 until ww) {
            val i = y * ww + x
            if (dist(x0 + x - cx, y0 + y - cy) <= near && lamp(i) && luma[i] > best) {
                best = luma[i]
                seedIdx = i
            }
        }
        if (seedIdx < 0) return 0
        val mask = BooleanArray(ww * wh)
        val queue = IntArray(ww * wh)
        var head = 0
        var tail = 0
        mask[seedIdx] = true
        queue[tail++] = seedIdx
        while (head < tail) {
            val i = queue[head++]
            val x = i % ww
            val y = i / ww
            for (dy in -1..1) for (dx in -1..1) {
                val nx = x + dx
                val ny = y + dy
                if (nx < 0 || ny < 0 || nx >= ww || ny >= wh) continue
                val j = ny * ww + nx
                if (!mask[j] && lamp(j)) {
                    mask[j] = true
                    queue[tail++] = j
                }
            }
        }
        val area = tail
        // För stort för en lampa (en lampa i taket, ett fönster): rör inget
        if (area > ww * wh / 3) return 0
        // Skenet runt lampan: vidga med ungefär halva lampans radie, minst 2 bildpunkter
        val grow = max(2, (sqrt(area / Math.PI).toFloat() * 0.8f + 1.5f).toInt())
        val fill = BooleanArray(ww * wh)
        for (k in 0 until tail) {
            val i = queue[k]
            val x = i % ww
            val y = i / ww
            for (dy in -grow..grow) for (dx in -grow..grow) {
                if (dx * dx + dy * dy > grow * grow) continue
                val nx = x + dx
                val ny = y + dy
                if (nx < 0 || ny < 0 || nx >= ww || ny >= wh) continue
                fill[ny * ww + nx] = true
            }
        }
        // Ytan får inte nå fönstrets kant (då saknas omgivning att fylla från)
        for (x in 0 until ww) if (fill[x] || fill[(wh - 1) * ww + x]) return 0
        for (y in 0 until wh) if (fill[y * ww] || fill[y * ww + ww - 1]) return 0
        // Brusets styrka: ringens spridning per färg
        var sr = 0.0
        var sg = 0.0
        var sb = 0.0
        var mr = 0.0
        var mg = 0.0
        var mb = 0.0
        var nr = 0
        for (y in 0 until wh) for (x in 0 until ww) {
            val d = dist(x0 + x - cx, y0 + y - cy)
            if (d !in inner..r) continue
            val c = px[(y0 + y) * w + x0 + x]
            val rr = (c shr 16 and 0xFF).toDouble()
            val g = (c shr 8 and 0xFF).toDouble()
            val b = (c and 0xFF).toDouble()
            mr += rr; mg += g; mb += b
            sr += rr * rr; sg += g * g; sb += b * b
            nr++
        }
        mr /= nr; mg /= nr; mb /= nr
        val noise = floatArrayOf(
            sqrt(max(0.0, sr / nr - mr * mr)).toFloat(),
            sqrt(max(0.0, sg / nr - mg * mg)).toFloat(),
            sqrt(max(0.0, sb / nr - mb * mb)).toFloat()
        ).map { min(it, 24f) * 0.7f }
        // Fyll från kanten och inåt: varje punkt får medelvärdet av redan kända grannar
        val r0 = FloatArray(ww * wh)
        val g0 = FloatArray(ww * wh)
        val b0 = FloatArray(ww * wh)
        val known = BooleanArray(ww * wh)
        for (i in 0 until ww * wh) {
            val c = px[(y0 + i / ww) * w + x0 + i % ww]
            r0[i] = (c shr 16 and 0xFF).toFloat()
            g0[i] = (c shr 8 and 0xFF).toFloat()
            b0[i] = (c and 0xFF).toFloat()
            known[i] = !fill[i]
        }
        var left = fill.count { it }
        val changedCount = left
        val next = ArrayList<Int>()
        var guard = 0
        while (left > 0 && guard++ < ww + wh) {
            next.clear()
            for (i in 0 until ww * wh) {
                if (known[i]) continue
                val x = i % ww
                val y = i / ww
                var n = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = x + dx
                    val ny = y + dy
                    if ((dx != 0 || dy != 0) && nx in 0 until ww && ny in 0 until wh && known[ny * ww + nx]) n++
                }
                if (n >= 2) next += i
            }
            if (next.isEmpty()) break
            val nrv = FloatArray(next.size)
            val ngv = FloatArray(next.size)
            val nbv = FloatArray(next.size)
            for ((k, i) in next.withIndex()) {
                val x = i % ww
                val y = i / ww
                var sw = 0f
                var ar = 0f
                var ag = 0f
                var ab = 0f
                for (dy in -2..2) for (dx in -2..2) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until ww || ny !in 0 until wh) continue
                    val j = ny * ww + nx
                    if (!known[j]) continue
                    val wgt = 1f / (dx * dx + dy * dy).coerceAtLeast(1)
                    sw += wgt
                    ar += r0[j] * wgt
                    ag += g0[j] * wgt
                    ab += b0[j] * wgt
                }
                nrv[k] = ar / sw
                ngv[k] = ag / sw
                nbv[k] = ab / sw
            }
            for ((k, i) in next.withIndex()) {
                r0[i] = nrv[k]
                g0[i] = ngv[k]
                b0[i] = nbv[k]
                known[i] = true
            }
            left -= next.size
        }
        if (left > 0) return 0
        // Brus som i omgivningen, så att ytan inte blir slät
        var state = seed * 1103515245 + 12345
        fun rnd(): Float {
            // Summan av tre likformiga ≈ normalfördelning med spridningen 1
            var s = 0f
            repeat(3) {
                state = state * 1103515245 + 12345
                s += ((state ushr 8) and 0xFFFF) / 65535f
            }
            return (s - 1.5f) * 2f
        }
        for (i in 0 until ww * wh) {
            if (!fill[i]) continue
            val n = rnd()
            val rr = (r0[i] + n * noise[0]).toInt().coerceIn(0, 255)
            val g = (g0[i] + n * noise[1]).toInt().coerceIn(0, 255)
            val b = (b0[i] + n * noise[2]).toInt().coerceIn(0, 255)
            val idx = (y0 + i / ww) * w + x0 + i % ww
            px[idx] = (px[idx] and 0xFF000000.toInt()) or (rr shl 16) or (g shl 8) or b
        }
        return changedCount
    }

    private fun dist(dx: Float, dy: Float) = sqrt(dx * dx + dy * dy)
}
