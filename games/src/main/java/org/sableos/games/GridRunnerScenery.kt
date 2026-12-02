package org.sableos.games

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.cos
import kotlin.math.sin

/**
 * Grid Runner: Overdrive's roadside: a sky glow, a skyline for each of the twelve sceneries (one per gate) and the
 * viaduct the highway runs on. Sizes are fractions of the board; [u] scales the few fixed pixel widths from 720 px.
 */
internal class GrSceneryPainter {
    private val horizon = Paint(Paint.ANTI_ALIAS_FLAG)
    private val farBldg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0D132B.toInt() }
    private val nearBldg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF161D3B.toInt() }
    private val deckTop = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2A2648.toInt() }
    private val deckMid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1E1B38.toInt() }
    private val deckShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0F0E22.toInt() }
    private val pillar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF171633.toInt() }
    private val railPost = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF474B75.toInt() }
    private val accent = Paint(Paint.ANTI_ALIAS_FLAG)
    private val neon = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val beam = Path()
    private val rect = RectF()
    private var u = 1f

    fun draw(
        canvas: Canvas,
        scenery: GrScenery,
        rail: Int,
        scroll: Float,
        elapsed: Float,
        w: Float,
        h: Float,
        unit: Float,
    ) {
        u = unit
        railPost.strokeWidth = 3f * u
        neon.strokeWidth = 3f * u
        val y = h * HORIZON
        val (top, low) =
            when (scenery) {
                GrScenery.CARGO_DOCKS, GrScenery.PLASMA_FOUNDRY, GrScenery.MAGLEV_YARDS -> 0xFF0C101C.toInt() to 0xFF2E2118.toInt()
                GrScenery.FINANCIAL_PLAZA, GrScenery.HOLO_DISTRICT, GrScenery.CITADEL_APPROACH -> 0xFF0D071C.toInt() to 0xFF33123D.toInt()
                GrScenery.ORBITAL_SKYWAY, GrScenery.DATA_TUNNEL, GrScenery.HYPER_CORE -> 0xFF030612.toInt() to 0xFF0C243B.toInt()
                else -> 0xFF070B1A.toInt() to 0xFF1C1940.toInt()
            }
        horizon.shader = LinearGradient(0f, 0f, 0f, y, top, low, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, y, horizon)
        horizon.shader = null
        when (scenery) {
            GrScenery.METRO_TOWERS -> metroTowers(canvas, rail, w, h, y)
            GrScenery.SYNTH_VILLAS -> synthVillas(canvas, w, h, y)
            GrScenery.OUTER_HOOD -> outerHood(canvas, w, h, y)
            GrScenery.CARGO_DOCKS -> cargoDocks(canvas, rail, w, h, y)
            GrScenery.PLASMA_FOUNDRY -> plasmaFoundry(canvas, rail, elapsed, w, h, y)
            GrScenery.MAGLEV_YARDS -> maglevYards(canvas, rail, w, h, y)
            GrScenery.FINANCIAL_PLAZA -> financialPlaza(canvas, rail, w, h, y)
            GrScenery.HOLO_DISTRICT -> holoDistrict(canvas, rail, elapsed, w, h, y)
            GrScenery.CITADEL_APPROACH -> citadelApproach(canvas, rail, elapsed, w, h, y)
            GrScenery.ORBITAL_SKYWAY -> orbitalSkyway(canvas, rail, w, h, y)
            GrScenery.DATA_TUNNEL -> dataTunnel(canvas, rail, scroll, w, h, y)
            GrScenery.HYPER_CORE -> hyperCore(canvas, rail, scroll, w, h, y)
        }
        viaduct(canvas, scenery, rail, scroll, w, h, y)
    }

    /** The fence along the horizon, the deck below it and the piers scrolling down both sides of the road. */
    private fun viaduct(
        canvas: Canvas,
        scenery: GrScenery,
        rail: Int,
        scroll: Float,
        w: Float,
        h: Float,
        y: Float,
    ) {
        val fence = y - h * 0.022f
        canvas.drawLine(0f, fence, w, fence, railPost)
        canvas.drawLine(0f, fence + h * 0.010f, w, fence + h * 0.010f, railPost)
        var px = 0f
        while (px < w) {
            canvas.drawLine(px, fence, px, y, railPost)
            px += w * 0.028f
        }
        canvas.drawRect(0f, y, w, y + h * 0.032f, deckTop)
        canvas.drawRect(0f, y + h * 0.032f, w, y + h * 0.095f, deckMid)
        canvas.drawRect(0f, y + h * 0.095f, w, h, deckShadow)
        accent.color = rail
        accent.alpha = 55
        canvas.drawRect(0f, y + h * 0.030f, w, y + h * 0.035f, accent)
        val stride = 0.22f
        var yn = 0.46f + (scroll * 0.65f) % stride - stride
        while (yn < 1.05f) {
            if (yn > 0.44f) {
                val py = yn * h
                val bh = h * 0.052f
                canvas.drawRect(0f, py, w * (0.21f - 0.14f * yn), py + bh, pillar)
                canvas.drawRect(w * (0.79f + 0.14f * yn), py, w, py + bh, pillar)
                accent.color = rail
                accent.alpha = if (scenery == GrScenery.DATA_TUNNEL) 150 else 75
                canvas.drawRect(w * 0.02f, py + bh * 0.4f, w * 0.055f, py + bh * 0.55f, accent)
                canvas.drawRect(w * 0.945f, py + bh * 0.4f, w * 0.98f, py + bh * 0.55f, accent)
            }
            yn += stride
        }
        accent.alpha = 255
    }

    // --- Stage 1: Neon Suburbs ---

    private fun metroTowers(
        canvas: Canvas,
        rail: Int,
        w: Float,
        h: Float,
        base: Float,
    ) {
        for ((x, bw, bh) in METRO_FAR) canvas.drawRect(w * x, base - h * bh, w * (x + bw), base, farBldg)
        METRO_NEAR.forEachIndexed { i, (x, bw, bh) ->
            val l = w * x
            val r = l + w * bw
            val top = base - h * bh
            canvas.drawRect(l, top, r, base, nearBldg)
            accent.color = if (i % 2 == 0) PINK else rail
            canvas.drawRect(l + 4f * u, top, r - 4f * u, top + 4f * u, accent)
            accent.alpha = 180
            canvas.drawRect(l + (r - l) * 0.22f, top + 14f * u, l + (r - l) * 0.28f, base - 14f * u, accent)
            canvas.drawRect(l + (r - l) * 0.55f, top + h * 0.04f, r - 8f * u, top + h * 0.04f + 4f * u, accent)
            canvas.drawRect(l + (r - l) * 0.55f, top + h * 0.09f, r - 12f * u, top + h * 0.09f + 4f * u, accent)
            accent.alpha = 255
        }
    }

    private fun synthVillas(
        canvas: Canvas,
        w: Float,
        h: Float,
        base: Float,
    ) {
        for ((lr, rr) in listOf(0f to 0.20f, 0.80f to 1f)) {
            val l = w * lr
            val r = w * rr
            canvas.drawRect(l, base - h * 0.16f, r, base, farBldg)
            canvas.drawRect(l, base - h * 0.10f, r, base, nearBldg)
            canvas.drawRect(l + w * 0.02f, base - h * 0.14f, r - w * 0.02f, base - h * 0.10f, deckTop)
            accent.color = CYAN
            canvas.drawRect(l + 10f * u, base - h * 0.055f, r - 10f * u, base - h * 0.038f, accent)
            accent.color = PINK
            canvas.drawRect(l + 14f * u, base - h * 0.11f, r - 14f * u, base - h * 0.102f, accent)
            for (pr in if (lr < 0.5f) listOf(0.04f, 0.14f) else listOf(0.86f, 0.96f)) {
                val px = w * pr
                val py = base - h * 0.21f
                neon.color = TEAL
                canvas.drawLine(px, base - h * 0.10f, px, py, neon)
                neon.color = PINK
                for (angle in listOf(-52.0, -22.0, 22.0, 52.0)) {
                    val rad = Math.toRadians(angle)
                    canvas.drawLine(px, py, px + (sin(rad) * w * 0.042f).toFloat(), py + (cos(rad) * h * 0.022f).toFloat(), neon)
                }
            }
        }
    }

    private fun outerHood(
        canvas: Canvas,
        w: Float,
        h: Float,
        base: Float,
    ) {
        listOf(0f, 0.065f, 0.13f, 0.805f, 0.87f, 0.935f).forEachIndexed { i, x ->
            val l = w * x
            val r = l + w * 0.062f
            val bh = h * (0.12f + (i % 3) * 0.045f)
            canvas.drawRect(l, base - bh, r, base, nearBldg)
            accent.color = if (i % 2 == 0) 0xFFFF2A85.toInt() else CYAN
            canvas.drawRect(l + 6f * u, base - bh + 10f * u, r - 6f * u, base - bh + 15f * u, accent)
            accent.color = AMBER
            canvas.drawRect(l + 8f * u, base - h * 0.055f, r - 8f * u, base - h * 0.047f, accent)
        }
    }

    // --- Stage 2: Industrial Viaduct ---

    private fun cargoDocks(
        canvas: Canvas,
        rail: Int,
        w: Float,
        h: Float,
        base: Float,
    ) {
        neon.color = SLATE
        neon.strokeWidth = 5f * u
        for (side in listOf(false, true)) {
            fun x(f: Float) = if (side) w * (1f - f) else w * f
            canvas.drawLine(x(0.05f), base, x(0.05f), base - h * 0.25f, neon)
            canvas.drawLine(x(0.12f), base, x(0.05f), base - h * 0.22f, neon)
            canvas.drawLine(x(0.01f), base - h * 0.21f, x(0.21f), base - h * 0.28f, neon)
        }
        neon.strokeWidth = 3f * u
        canvas.drawRect(w * 0.01f, base - h * 0.07f, w * 0.17f, base, nearBldg)
        canvas.drawRect(w * 0.83f, base - h * 0.07f, w * 0.99f, base, nearBldg)
        accent.color = rail
        canvas.drawCircle(w * 0.20f, base - h * 0.275f, 5f * u, accent)
        canvas.drawCircle(w * 0.80f, base - h * 0.275f, 5f * u, accent)
    }

    private fun plasmaFoundry(
        canvas: Canvas,
        rail: Int,
        elapsed: Float,
        w: Float,
        h: Float,
        base: Float,
    ) {
        listOf(0.02f, 0.09f, 0.85f, 0.92f).forEachIndexed { i, x ->
            val l = w * x
            val r = l + w * 0.052f
            val top = base - h * (0.22f + (i % 2) * 0.06f)
            canvas.drawRect(l, top, r, base, nearBldg)
            accent.color = 0xFFFF6B00.toInt()
            accent.alpha = (140 + (sin(elapsed * 5f + i) * 70f).toInt()).coerceIn(60, 230)
            canvas.drawRect(l + 4f * u, top - 8f * u, r - 4f * u, top + 4f * u, accent)
            accent.alpha = 255
        }
        accent.color = rail
        canvas.drawRect(w * 0.01f, base - h * 0.09f, w * 0.17f, base - h * 0.075f, accent)
        canvas.drawRect(w * 0.83f, base - h * 0.09f, w * 0.99f, base - h * 0.075f, accent)
    }

    private fun maglevYards(
        canvas: Canvas,
        rail: Int,
        w: Float,
        h: Float,
        base: Float,
    ) {
        canvas.drawRect(w * 0.02f, base - h * 0.20f, w * 0.10f, base, farBldg)
        canvas.drawRect(w * 0.90f, base - h * 0.20f, w * 0.98f, base, farBldg)
        neon.color = rail
        neon.strokeWidth = 4f * u
        canvas.drawLine(0f, base - h * 0.12f, w * 0.20f, base - h * 0.12f, neon)
        canvas.drawLine(w * 0.80f, base - h * 0.12f, w, base - h * 0.12f, neon)
        neon.strokeWidth = 3f * u
    }

    // --- Stage 3: Corporate Core ---

    private fun financialPlaza(
        canvas: Canvas,
        rail: Int,
        w: Float,
        h: Float,
        base: Float,
    ) {
        listOf(0.01f, 0.085f, 0.84f, 0.915f).forEachIndexed { i, x ->
            val l = w * x
            val r = l + w * 0.068f
            val top = base - h * (0.25f + (i % 2) * 0.06f)
            canvas.drawRect(l, top, r, base, nearBldg)
            accent.color = rail
            canvas.drawRect(l + (r - l) * 0.45f, top + 6f * u, l + (r - l) * 0.55f, base, accent)
        }
    }

    private fun holoDistrict(
        canvas: Canvas,
        rail: Int,
        elapsed: Float,
        w: Float,
        h: Float,
        base: Float,
    ) {
        financialPlaza(canvas, rail, w, h, base)
        val pulse = (140 + (sin(elapsed * 4f) * 60f).toInt()).coerceIn(80, 220)
        neon.color = TEAL
        neon.alpha = pulse
        rect.set(w * 0.02f, base - h * 0.22f, w * 0.17f, base - h * 0.12f)
        canvas.drawRoundRect(rect, 8f * u, 8f * u, neon)
        neon.color = rail
        neon.alpha = pulse
        rect.set(w * 0.83f, base - h * 0.24f, w * 0.98f, base - h * 0.14f)
        canvas.drawRoundRect(rect, 8f * u, 8f * u, neon)
        neon.alpha = 255
    }

    private fun citadelApproach(
        canvas: Canvas,
        rail: Int,
        elapsed: Float,
        w: Float,
        h: Float,
        base: Float,
    ) {
        canvas.drawRect(0f, base - h * 0.26f, w * 0.16f, base, farBldg)
        canvas.drawRect(w * 0.84f, base - h * 0.26f, w, base, farBldg)
        val sweep = sin(elapsed * 1.6f) * w * 0.14f
        accent.color = rail
        accent.alpha = 45
        beam.reset()
        beam.moveTo(w * 0.08f, base - h * 0.24f)
        beam.lineTo(w * 0.12f + sweep, 0f)
        beam.lineTo(w * 0.20f + sweep, 0f)
        beam.close()
        canvas.drawPath(beam, accent)
        beam.reset()
        beam.moveTo(w * 0.92f, base - h * 0.24f)
        beam.lineTo(w * 0.88f - sweep, 0f)
        beam.lineTo(w * 0.80f - sweep, 0f)
        beam.close()
        canvas.drawPath(beam, accent)
        accent.alpha = 255
    }

    // --- Stage 4: Overdrive Grid ---

    private fun orbitalSkyway(
        canvas: Canvas,
        rail: Int,
        w: Float,
        h: Float,
        base: Float,
    ) {
        accent.color = WHITE
        for ((sx, sy) in STARS) canvas.drawCircle(w * sx, h * sy, 2.5f * u, accent)
        neon.color = rail
        canvas.drawLine(w * 0.08f, base, w * 0.08f, base - h * 0.24f, neon)
        canvas.drawLine(w * 0.92f, base, w * 0.92f, base - h * 0.24f, neon)
    }

    private fun dataTunnel(
        canvas: Canvas,
        rail: Int,
        scroll: Float,
        w: Float,
        h: Float,
        base: Float,
    ) {
        neon.color = rail
        neon.alpha = 110
        val step = h * 0.055f
        var y = (scroll * h) % step
        while (y < base) {
            canvas.drawLine(0f, y, w * 0.22f, y, neon)
            canvas.drawLine(w * 0.78f, y, w, y, neon)
            y += step
        }
        neon.alpha = 255
    }

    private fun hyperCore(
        canvas: Canvas,
        rail: Int,
        scroll: Float,
        w: Float,
        h: Float,
        base: Float,
    ) {
        dataTunnel(canvas, rail, scroll, w, h, base)
        neon.color = TEAL
        neon.alpha = 90
        for (x in listOf(0.06f, 0.14f, 0.86f, 0.94f)) canvas.drawLine(w * x, 0f, w * x, base, neon)
        neon.alpha = 255
    }

    private companion object {
        /** Where the sky meets the viaduct, as a fraction of the board's height. */
        const val HORIZON = 0.37f
        const val WHITE = -1
        val PINK = 0xFFFF5CA8.toInt()
        val CYAN = 0xFF00E5FF.toInt()
        val TEAL = 0xFF00F5D4.toInt()
        val AMBER = 0xFFFFB703.toInt()
        val SLATE = 0xFF475569.toInt()

        /** Left edge, width and height of each tower, as fractions of the board. */
        val METRO_FAR =
            listOf(
                Triple(0.00f, 0.08f, 0.25f),
                Triple(0.07f, 0.07f, 0.19f),
                Triple(0.13f, 0.08f, 0.28f),
                Triple(0.79f, 0.07f, 0.26f),
                Triple(0.85f, 0.08f, 0.21f),
                Triple(0.92f, 0.08f, 0.27f),
            )
        val METRO_NEAR =
            listOf(
                Triple(0.01f, 0.055f, 0.18f),
                Triple(0.08f, 0.055f, 0.24f),
                Triple(0.145f, 0.045f, 0.14f),
                Triple(0.81f, 0.050f, 0.17f),
                Triple(0.87f, 0.060f, 0.23f),
                Triple(0.94f, 0.055f, 0.19f),
            )
        val STARS = listOf(0.04f to 0.14f, 0.11f to 0.21f, 0.17f to 0.16f, 0.84f to 0.15f, 0.91f to 0.23f, 0.96f to 0.13f)
    }
}
