package org.sableos.games

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import java.util.Locale
import kotlin.random.Random

/**
 * Draws Grid Runner: Overdrive on the board's Android canvas: the scenery, the perspective highway, every car, the
 * gates, the HUD and the garage and crash panels. The board is square, and every size is a fraction of its width,
 * so the same frame fits the Q25's 720 x 720 and the Titan 2's 1440 x 1440. [u] turns a length tuned at 720 px
 * into this board's pixels.
 */
internal class GrRenderer(
    private val context: Context,
) {
    private val scenery = GrSceneryPainter()

    private fun drawable(id: Int): Drawable? = context.getDrawable(id)?.mutate()

    private val vehicles =
        mapOf(
            "viper_01" to drawable(R.drawable.gr_car_viper),
            "aegis_x" to drawable(R.drawable.gr_car_aegis),
            "spectre_9" to drawable(R.drawable.gr_car_spectre),
            "hyperion_v" to drawable(R.drawable.gr_car_hyperion),
        )
    private val sedan = drawable(R.drawable.gr_traffic_sedan)
    private val truck = drawable(R.drawable.gr_traffic_truck)
    private val van = drawable(R.drawable.gr_traffic_van)
    private val cruiser = drawable(R.drawable.gr_police_cruiser)
    private val drone = drawable(R.drawable.gr_interceptor_drone)
    private val shakeRng = Random(7)

    private var u = 1f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val beam = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keycapText =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }

    // The road narrows toward the horizon: its edges at depth y (0 top, 1 bottom) of a board w wide.
    private fun roadLeft(
        y: Float,
        w: Float,
    ) = w * (0.21f - 0.14f * y)

    private fun roadRight(
        y: Float,
        w: Float,
    ) = w * (0.79f + 0.14f * y)

    private fun laneX(
        lanePos: Float,
        y: Float,
        w: Float,
    ): Float {
        val l = roadLeft(y, w)
        return l + (roadRight(y, w) - l) / GrRun.LANES * (lanePos + 0.5f)
    }

    private fun persp(y: Float) = (0.58f + 0.52f * y).coerceIn(0.45f, 1.25f)

    /** The highway and scenery with nothing on it, scrolling gently: behind the garage before a run. */
    fun drawIdle(
        canvas: Canvas,
        w: Float,
        scroll: Float,
        elapsed: Float,
    ) {
        u = w / BASE
        val first = GridRunnerData.stages.first()
        canvas.drawColor(first.skyColor)
        scenery.draw(canvas, first.scenery, first.railColor, scroll * 0.4f, elapsed, w, w, u)
        drawRoad(canvas, first.railColor, scroll, w, w)
    }

    fun drawRun(
        canvas: Canvas,
        r: GrRun,
        paint: GrPaint,
        keys: List<String>,
        w: Float,
    ) {
        u = w / BASE
        val h = w
        canvas.save()
        if (r.shake > 0.2f) {
            val s = r.shake * u
            canvas.translate((shakeRng.nextFloat() - 0.5f) * 2f * s, (shakeRng.nextFloat() - 0.5f) * 2f * s)
        }
        canvas.drawColor(r.stage.skyColor)
        scenery.draw(canvas, r.scenery, r.stage.railColor, r.sceneryScroll, r.elapsed, w, h, u)
        drawRoad(canvas, r.stage.railColor, r.roadScroll, w, h)
        r.traffic.forEach { drawCar(canvas, it, r.elapsed, w, h) }
        r.police.forEach { drawCop(canvas, it, w, h) }
        r.drones.forEach { drawDrone(canvas, it, w, h) }
        val px = laneX(r.lanePos, r.carY, w)
        val py = r.carY * h
        if (r.jammerActive) {
            stroke.color = 0xBB9D4EDD.toInt()
            stroke.strokeWidth = 9f * u
            canvas.drawCircle(px, py, r.jammerRadius * w, stroke)
        }
        drawPlayer(canvas, r, paint, px, py, w)
        r.gate?.let { drawGate(canvas, it, r.stage.railColor, w, h) }
        r.sparks.forEach {
            fill.color = it.color
            canvas.drawCircle(laneX(it.lanePos, it.y, w), it.y * h, w * 0.008f, fill)
        }
        bold.textAlign = Paint.Align.CENTER
        bold.textSize = w * 0.038f
        r.popups.forEach {
            bold.color = it.color
            canvas.drawText(it.text, laneX(it.lanePos, it.y, w), it.y * h, bold)
        }
        canvas.restore()
        if (r.flash > 0.02f) {
            fill.color = r.stage.railColor
            fill.alpha = (r.flash * 160).toInt().coerceIn(0, 180)
            canvas.drawRect(0f, 0f, w, h, fill)
            fill.alpha = 255
        }
        drawTopHud(canvas, r, w, h)
        drawBanner(canvas, r, w, h)
        drawDeck(canvas, r, keys, w, h)
        if (r.phase == GrPhase.Crashed) drawCrashed(canvas, r, w, h)
    }

    // --- The road and the cars ---

    private fun drawRoad(
        canvas: Canvas,
        rail: Int,
        scroll: Float,
        w: Float,
        h: Float,
    ) {
        val tl = roadLeft(0f, w)
        val tr = roadRight(0f, w)
        val bl = roadLeft(1f, w)
        val br = roadRight(1f, w)
        path.reset()
        path.moveTo(tl, 0f)
        path.lineTo(tr, 0f)
        path.lineTo(br, h)
        path.lineTo(bl, h)
        path.close()
        fill.shader = LinearGradient(0f, 0f, 0f, h, 0xFF11172E.toInt(), 0xFF1C2545.toInt(), Shader.TileMode.CLAMP)
        canvas.drawPath(path, fill)
        fill.shader = null

        stroke.color = 0x24FFFFFF
        stroke.strokeWidth = 2.5f * u
        val streak = 0.22f
        val sStart = (scroll % streak) - streak
        for (lane in 0 until GrRun.LANES) {
            var y = sStart + lane * 0.05f
            while (y < 1f) {
                segment(canvas, laneX(lane.toFloat(), y.coerceAtLeast(0f), w), y, laneX(lane.toFloat(), (y + 0.08f).coerceAtMost(1f), w), y + 0.08f, h)
                y += streak
            }
        }
        stroke.color = rail
        stroke.alpha = 185
        stroke.strokeWidth = 4.5f * u
        canvas.drawLine(w * 0.5f - 5f * u, 0f, w * 0.5f - 9f * u, h, stroke)
        canvas.drawLine(w * 0.5f + 5f * u, 0f, w * 0.5f + 9f * u, h, stroke)
        stroke.alpha = 155
        stroke.strokeWidth = 5f * u
        val stride = 0.11f
        val start = (scroll % stride) - stride
        for (div in listOf(1, 3)) {
            var y = start
            while (y < 1f) {
                val y0 = y.coerceAtLeast(0f)
                val y1 = (y + 0.055f).coerceAtMost(1f)
                val x0 = roadLeft(y0, w) + (roadRight(y0, w) - roadLeft(y0, w)) * div / GrRun.LANES
                val x1 = roadLeft(y1, w) + (roadRight(y1, w) - roadLeft(y1, w)) * div / GrRun.LANES
                segment(canvas, x0, y, x1, y + 0.055f, h)
                y += stride
            }
        }
        stroke.strokeCap = Paint.Cap.ROUND
        for ((alpha, width) in listOf(65 to 0.036f, 215 to 0.014f)) {
            stroke.color = rail
            stroke.alpha = alpha
            stroke.strokeWidth = w * width
            canvas.drawLine(tl, 0f, bl, h, stroke)
            canvas.drawLine(tr, 0f, br, h, stroke)
        }
        stroke.color = WHITE
        stroke.strokeWidth = w * 0.005f
        canvas.drawLine(tl, 0f, bl, h, stroke)
        canvas.drawLine(tr, 0f, br, h, stroke)
        stroke.strokeCap = Paint.Cap.BUTT
        stroke.alpha = 255
    }

    /** A dash between depths [y0] and [y1], clipped to the board. */
    private fun segment(
        canvas: Canvas,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        h: Float,
    ) {
        val a = y0.coerceAtLeast(0f)
        val b = y1.coerceAtMost(1f)
        if (b > a) canvas.drawLine(x0, a * h, x1, b * h, stroke)
    }

    private fun drawCar(
        canvas: Canvas,
        car: GrCar,
        elapsed: Float,
        w: Float,
        h: Float,
    ) {
        val cx = laneX(car.lanePos, car.y, w)
        val cy = car.y * h
        val truckish = car.type == GrTrafficType.Truck
        val bw = w * (if (truckish) 0.132f else 0.118f) * persp(car.y)
        val bh = bw * (if (truckish) 2.05f else 1.62f)
        lights(canvas, cx, cy, bw, bh, 0x50FFF1B8, 0x55FF6B35, 0.62f, 0.40f)
        if (car.type == GrTrafficType.Van && car.willShiftTo >= 0 && (elapsed * 12).toInt() % 2 == 0) {
            fill.color = 0xFFFFB703.toInt()
            canvas.drawCircle(if (car.willShiftTo > car.lane) cx + bw * 0.55f else cx - bw * 0.55f, cy, 8f * u * persp(car.y), fill)
        }
        shadow(canvas, cx, cy, bw, bh)
        val d =
            when (car.type) {
                GrTrafficType.Truck -> truck
                GrTrafficType.Van -> van
                GrTrafficType.Sedan -> sedan
            }
        place(canvas, d, cx, cy, bw, bh, 255)
    }

    private fun drawCop(
        canvas: Canvas,
        cop: GrCop,
        w: Float,
        h: Float,
    ) {
        val cx = laneX(cop.lanePos, cop.y, w)
        val cy = cop.y * h
        val cw = w * 0.124f * persp(cop.y)
        val ch = cw * 1.64f
        lights(canvas, cx, cy, cw, ch, 0x55FFFFFF, 0x55FF2A55, 0.68f, 0.42f)
        if (cop.stunnedTimer <= 0f) {
            val red = kotlin.math.sin(cop.sirenPhase) > 0f
            cone(canvas, cx - cw * 0.26f, cy - ch * 0.08f, cw * 0.85f, -ch * 0.85f, if (red) 0x99FF1E42.toInt() else 0x2AFF1E42)
            cone(canvas, cx + cw * 0.26f, cy - ch * 0.08f, cw * 0.85f, -ch * 0.85f, if (red) 0x2A00A8FF else 0x9900A8FF.toInt())
            if (cop.ramTelegraphTimer > 0f || cop.ramming) {
                cone(canvas, cx, cy + ch * 0.45f, cw * 0.55f, if (cop.ramming) ch * 0.95f else ch * 0.45f, 0xCCFF1E42.toInt())
            }
        }
        shadow(canvas, cx, cy, cw, ch)
        place(canvas, cruiser, cx, cy, cw, ch, if (cop.stunnedTimer > 0f) 110 else 255)
    }

    private fun drawDrone(
        canvas: Canvas,
        d: GrDrone,
        w: Float,
        h: Float,
    ) {
        val cx = laneX(d.lanePos, d.y, w)
        val cy = d.y * h
        val ds = w * 0.105f * persp(d.y)
        if (d.stunnedTimer <= 0f) {
            cone(canvas, cx - ds * 0.22f, cy + ds * 0.36f, ds * 0.65f, ds * 1.45f, 0x88FF2A55.toInt())
            cone(canvas, cx + ds * 0.22f, cy + ds * 0.36f, ds * 0.65f, ds * 1.45f, 0x88FF2A55.toInt())
        }
        shadow(canvas, cx, cy + ds * 0.12f, ds * 0.85f, ds * 0.75f)
        place(canvas, drone, cx, cy, ds, ds, if (d.stunnedTimer > 0f) 110 else 255)
    }

    private fun drawPlayer(
        canvas: Canvas,
        r: GrRun,
        paint: GrPaint,
        px: Float,
        py: Float,
        w: Float,
    ) {
        val carW = w * 0.135f * persp(r.carY)
        val carH = carW * 1.56f
        canvas.save()
        canvas.translate(px, py)
        canvas.rotate(r.tiltDeg)
        cone(canvas, -carW * 0.26f, -carH * 0.45f, carW * 0.36f, -carH * 0.72f, 0x44E0FBFC)
        cone(canvas, carW * 0.26f, -carH * 0.45f, carW * 0.36f, -carH * 0.72f, 0x44E0FBFC)
        val thrust = r.mode == GrMode.Thrust
        val trail = if (thrust) carH * (0.98f + shakeRng.nextFloat() * 0.22f) else carH * 0.62f
        val trailColor = ((if (thrust) 0xCC else 0x66) shl 24) or (paint.glow and RGB)
        cone(canvas, -carW * 0.24f, carH * 0.44f, carW * 0.28f, trail, trailColor)
        cone(canvas, carW * 0.24f, carH * 0.44f, carW * 0.28f, trail, trailColor)
        if (r.mode == GrMode.Shield && r.energy >= 15f) {
            rect.set(-carW * 0.68f, -carH * 0.56f, carW * 0.68f, carH * 0.56f)
            fill.color = (0x1A shl 24) or (paint.glow and RGB)
            canvas.drawOval(rect, fill)
            stroke.color = (0x77 shl 24) or (paint.glow and RGB)
            stroke.strokeWidth = 4f * u
            canvas.drawOval(rect, stroke)
        }
        shadow(canvas, 0f, 0f, carW, carH)
        drawVehicle(canvas, r.vehicle.id, paint, 0f, 0f, carW, carH, if (r.ghostTimer > 0f) 115 else 255)
        canvas.restore()
    }

    /** A car in the player's paint: the first trim is the car's own colours, the others tint it. */
    private fun drawVehicle(
        canvas: Canvas,
        id: String,
        paint: GrPaint,
        cx: Float,
        cy: Float,
        cw: Float,
        ch: Float,
        alpha: Int,
    ) {
        val d = vehicles[id] ?: vehicles.getValue("viper_01")
        d?.colorFilter = if (paint == GridRunnerData.paints.first()) null else PorterDuffColorFilter(paint.swatch, PorterDuff.Mode.MULTIPLY)
        place(canvas, d, cx, cy, cw, ch, alpha)
        d?.colorFilter = null
    }

    private fun place(
        canvas: Canvas,
        d: Drawable?,
        cx: Float,
        cy: Float,
        cw: Float,
        ch: Float,
        alpha: Int,
    ) {
        d ?: return
        d.alpha = alpha
        d.setBounds((cx - cw / 2).toInt(), (cy - ch / 2).toInt(), (cx + cw / 2).toInt(), (cy + ch / 2).toInt())
        d.draw(canvas)
    }

    /** Twin headlights up the road and twin tail lights down it. */
    private fun lights(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        bw: Float,
        bh: Float,
        head: Int,
        tail: Int,
        headLen: Float,
        tailLen: Float,
    ) {
        for (side in listOf(-1f, 1f)) {
            cone(canvas, cx + side * bw * 0.25f, cy - bh * 0.44f, bw * 0.34f, -bh * headLen, head)
            cone(canvas, cx + side * bw * 0.26f, cy + bh * 0.46f, bw * 0.26f, bh * tailLen, tail)
        }
    }

    private fun shadow(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        w: Float,
        h: Float,
    ) {
        fill.color = 0x8C040712.toInt()
        rect.set(cx - w * 0.56f, cy - h * 0.42f, cx + w * 0.56f, cy + h * 0.55f)
        canvas.drawRoundRect(rect, w * 0.38f, w * 0.38f, fill)
    }

    /** A light beam from ([x], [y]) [length] long (negative is up), fading out. */
    private fun cone(
        canvas: Canvas,
        x: Float,
        y: Float,
        spread: Float,
        length: Float,
        color: Int,
    ) {
        val end = y + length
        path.reset()
        path.moveTo(x - spread * 0.30f, y)
        path.lineTo(x + spread * 0.30f, y)
        path.lineTo(x + spread * 0.65f, end)
        path.lineTo(x - spread * 0.65f, end)
        path.close()
        beam.shader = LinearGradient(x, y, x, end, color, color and RGB, Shader.TileMode.CLAMP)
        canvas.drawPath(path, beam)
        beam.shader = null
    }

    // --- Gates ---

    private fun drawGate(
        canvas: Canvas,
        live: GrLiveGate,
        rail: Int,
        w: Float,
        h: Float,
    ) {
        val y = live.y
        val ground = y * h
        val left = roadLeft(y, w)
        val right = roadRight(y, w)
        val mid = (left + right) * 0.5f
        val sc = persp(y)
        val clearance = h * 0.065f * sc
        val bottom = ground - clearance
        val top = bottom - h * 0.095f * sc
        stroke.strokeWidth = 4f * u * sc
        stroke.color = rail
        stroke.alpha = 110
        canvas.drawLine(left, ground, right, ground, stroke)
        stroke.strokeWidth = 7f * u * sc
        stroke.color = 0xFF334155.toInt()
        canvas.drawLine(left, ground, left, top, stroke)
        canvas.drawLine(right, ground, right, top, stroke)
        bold.textAlign = Paint.Align.CENTER
        bold.color = WHITE
        val g = live.gate
        val gap = 6f * u
        when {
            g.kind.split -> {
                canvas.drawLine(mid, bottom + clearance * 0.4f, mid, top - 4f * u, stroke)
                panel(canvas, left + gap, top, mid - gap, bottom, 14f * u * sc, 0xDD00C896.toInt(), 0x88005F4B.toInt(), 0xFF52FFD6.toInt(), 4f * u * sc)
                bold.textSize = w * 0.032f * sc
                label(canvas, g.leftLabel)
                panel(canvas, mid + gap, top, right - gap, bottom, 14f * u * sc, 0xDDFFB703.toInt(), 0x888A5A00.toInt(), 0xFFFFF099.toInt(), 4f * u * sc)
                label(canvas, g.rightLabel)
            }

            g.kind.precision -> {
                canvas.drawLine(left, top + (bottom - top) * 0.4f, right, top + (bottom - top) * 0.4f, stroke)
                val laneW = (right - left) / GrRun.LANES
                val bx = left + laneW * live.bonusLane
                fill.color = 0x30FFB703
                canvas.drawRect(bx + 4f * u, bottom, bx + laneW - 4f * u, ground, fill)
                panel(canvas, bx + 4f * u, top, bx + laneW - 4f * u, bottom, 12f * u * sc, 0xEEFFB703.toInt(), 0x99A66300.toInt(), WHITE, 3.5f * u * sc)
                bold.textSize = w * 0.026f * sc
                label(canvas, g.leftLabel)
            }

            else -> {
                rect.set(left + 4f * u, top, right - 4f * u, bottom)
                fill.shader = LinearGradient(rect.left, top, rect.right, bottom, rail, 0xCC0A1124.toInt(), Shader.TileMode.CLAMP)
                canvas.drawRoundRect(rect, 16f * u * sc, 16f * u * sc, fill)
                fill.shader = null
                stroke.color = WHITE
                stroke.strokeWidth = 4.5f * u * sc
                canvas.drawRoundRect(rect, 16f * u * sc, 16f * u * sc, stroke)
                bold.textSize = w * 0.034f * sc
                label(canvas, "${g.leftLabel}  //  ${g.rightLabel}")
            }
        }
        stroke.alpha = 255
    }

    /** A gate board: a vertical gradient with an outline; leaves [rect] set for [label]. */
    private fun panel(
        canvas: Canvas,
        l: Float,
        t: Float,
        r: Float,
        b: Float,
        corner: Float,
        from: Int,
        to: Int,
        edge: Int,
        edgeWidth: Float,
    ) {
        rect.set(l, t, r, b)
        fill.shader = LinearGradient(l, t, l, b, from, to, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, corner, corner, fill)
        fill.shader = null
        stroke.color = edge
        stroke.strokeWidth = edgeWidth
        canvas.drawRoundRect(rect, corner, corner, stroke)
    }

    private fun label(
        canvas: Canvas,
        text: String,
    ) = canvas.drawText(text, rect.centerX(), rect.centerY() + bold.textSize * 0.35f, bold)

    // --- HUD ---

    private fun glass(
        canvas: Canvas,
        l: Float,
        t: Float,
        r: Float,
        b: Float,
        corner: Float,
        edge: Int,
    ) {
        rect.set(l, t, r, b)
        fill.color = 0xCC0A1124.toInt()
        canvas.drawRoundRect(rect, corner, corner, fill)
        stroke.color = edge
        stroke.strokeWidth = 4f * u
        canvas.drawRoundRect(rect, corner, corner, stroke)
    }

    private fun drawTopHud(
        canvas: Canvas,
        r: GrRun,
        w: Float,
        h: Float,
    ) {
        val rail = r.stage.railColor
        glass(canvas, w * 0.025f, h * 0.018f, w * 0.975f, h * 0.118f, 20f * u, rail)
        bold.textAlign = Paint.Align.LEFT
        bold.textSize = w * 0.031f
        bold.color = 0xFFE6F7FF.toInt()
        canvas.drawText(String.format(Locale.US, "DIST: %.2f KM", r.km), w * 0.05f, h * 0.058f, bold)
        bold.textSize = w * 0.024f
        bold.color = rail
        canvas.drawText("STAGE ${r.stage.index}", w * 0.05f, h * 0.095f, bold)
        bold.textAlign = Paint.Align.CENTER
        bold.textSize = w * 0.032f
        bold.color = 0xFFFF9E5E.toInt()
        canvas.drawText(r.stage.name, w * 0.5f, h * 0.058f, bold)
        bold.textSize = w * 0.026f
        bold.color = WHITE
        canvas.drawText(r.sceneryLabel, w * 0.5f, h * 0.096f, bold)
        bold.textAlign = Paint.Align.RIGHT
        bold.textSize = w * 0.030f
        bold.color = 0xFFFFD166.toInt()
        canvas.drawText("BOUNTY: ${r.credits} CR", w * 0.95f, h * 0.058f, bold)
        bold.color = 0xFF72EFDD.toInt()
        canvas.drawText("SPEED: ${r.speedKmh.toInt()} KM/H", w * 0.95f, h * 0.096f, bold)
    }

    private fun drawBanner(
        canvas: Canvas,
        r: GrRun,
        w: Float,
        h: Float,
    ) {
        if (r.bannerTimer <= 0f) return
        glass(canvas, w * 0.10f, h * 0.145f, w * 0.90f, h * 0.235f, 18f * u, r.stage.railColor)
        bold.textAlign = Paint.Align.CENTER
        bold.color = r.stage.railColor
        bold.textSize = w * 0.036f
        canvas.drawText(r.bannerTitle, w * 0.5f, h * 0.184f, bold)
        bold.color = WHITE
        bold.textSize = w * 0.025f
        canvas.drawText(r.bannerSubtitle, w * 0.5f, h * 0.218f, bold)
    }

    /** The three reactor buttons along the bottom, each with its key; the active one shows the energy. */
    private fun drawDeck(
        canvas: Canvas,
        r: GrRun,
        keys: List<String>,
        w: Float,
        h: Float,
    ) {
        rect.set(w * 0.03f, h * DECK_TOP, w * 0.97f, h * 0.982f)
        fill.color = 0xCC0A1124.toInt()
        canvas.drawRoundRect(rect, 24f * u, 24f * u, fill)
        stroke.shader = LinearGradient(rect.left, 0f, rect.right, 0f, 0xFFFF5CA8.toInt(), 0xFF00E5FF.toInt(), Shader.TileMode.CLAMP)
        stroke.strokeWidth = 4f * u
        canvas.drawRoundRect(rect, 24f * u, 24f * u, stroke)
        stroke.shader = null
        val energy = (r.energy / GridRunnerData.reactor.maxEnergy).coerceIn(0f, 1f)
        GrMode.entries.forEachIndexed { i, mode ->
            val active = r.mode == mode
            val box = RectF(w * DECK_X[i], h * 0.898f, w * DECK_X[i] + w * DECK_W, h * 0.968f)
            fill.color = 0x99131C31.toInt()
            canvas.drawRoundRect(box, 28f * u, 28f * u, fill)
            if (active) {
                fill.color = DECK_FILL[i]
                val inset = 8f * u
                canvas.drawRoundRect(box.left + inset, box.top + inset, box.left + inset + (box.width() - inset * 2) * energy, box.bottom - inset, 20f * u, 20f * u, fill)
            }
            stroke.color = if (active) 0xFF00E5FF.toInt() else 0xFF475569.toInt()
            stroke.strokeWidth = (if (active) 5f else 2.5f) * u
            canvas.drawRoundRect(box, 28f * u, 28f * u, stroke)
            val cap = box.height() * 0.64f
            val capL = box.left + box.height() * 0.22f
            rect.set(capL, box.centerY() - cap / 2f, capL + cap, box.centerY() + cap / 2f)
            fill.color = if (active) 0xFFE0FBFC.toInt() else 0xFF64748B.toInt()
            canvas.drawRoundRect(rect, 8f * u, 8f * u, fill)
            keycapText.textSize = cap * 0.62f
            canvas.drawText(keys.getOrElse(i) { "?" }, rect.centerX(), rect.centerY() + keycapText.textSize * 0.35f, keycapText)
            bold.textAlign = Paint.Align.LEFT
            bold.textSize = w * 0.031f
            bold.color = if (active) 0xFFFFE169.toInt() else 0xFF64748B.toInt()
            canvas.drawText(mode.name.uppercase(Locale.US), rect.right + w * 0.018f, box.centerY() + bold.textSize * 0.35f, bold)
        }
    }

    private fun drawCrashed(
        canvas: Canvas,
        r: GrRun,
        w: Float,
        h: Float,
    ) {
        fill.color = SCRIM
        canvas.drawRect(0f, 0f, w, h, fill)
        bold.textAlign = Paint.Align.CENTER
        centred(canvas, "GRID BREACHED", 0xFFFF2A55.toInt(), w * 0.072f, w, h * 0.36f)
        centred(canvas, String.format(Locale.US, "RUN: %.2f KM   |   +%d CR BANKED", r.km, r.credits), 0xFFE6F7FF.toInt(), w * 0.038f, w, h * 0.45f)
        centred(canvas, "ENTER OR SPACE: RIDE AGAIN", 0xFF00E5FF.toInt(), w * 0.034f, w, h * 0.60f)
        centred(canvas, "N: GARAGE   ·   BACK: MENU", 0xFFCBD5E1.toInt(), w * 0.028f, w, h * 0.67f)
    }

    private fun centred(
        canvas: Canvas,
        text: String,
        color: Int,
        size: Float,
        w: Float,
        y: Float,
    ) {
        bold.color = color
        bold.textSize = size
        canvas.drawText(text, w * 0.5f, y, bold)
    }

    /** Before a run: the Viper-01 in the chosen paint, the five paints, the best run and the credits banked. */
    fun drawGarage(
        canvas: Canvas,
        paintIndex: Int,
        progress: GrProgress,
        w: Float,
    ) {
        u = w / BASE
        val h = w
        val paint = GridRunnerData.paints[paintIndex]
        fill.color = SCRIM
        canvas.drawRect(0f, 0f, w, h, fill)
        rect.set(w * 0.06f, h * 0.06f, w * 0.94f, h * 0.94f)
        fill.color = 0xE6081226.toInt()
        canvas.drawRoundRect(rect, 24f * u, 24f * u, fill)
        stroke.color = 0xFF00E5FF.toInt()
        stroke.strokeWidth = 4f * u
        canvas.drawRoundRect(rect, 24f * u, 24f * u, stroke)
        bold.textAlign = Paint.Align.CENTER
        centred(canvas, "GARAGE: PICK YOUR PAINT", 0xFFFFD166.toInt(), w * 0.030f, w, h * 0.135f)
        centred(canvas, GridRunnerData.vehicles.first().name, WHITE, w * 0.048f, w, h * 0.195f)
        val show = RectF(w * 0.16f, h * 0.23f, w * 0.84f, h * 0.56f)
        fill.color = 0x99131C31.toInt()
        canvas.drawRoundRect(show, 20f * u, 20f * u, fill)
        stroke.color = paint.glow
        canvas.drawRoundRect(show, 20f * u, 20f * u, stroke)
        fill.color = (0x33 shl 24) or (paint.glow and RGB)
        canvas.drawCircle(show.centerX(), show.centerY(), w * 0.16f, fill)
        val pw = w * 0.19f
        drawVehicle(canvas, "viper_01", paint, show.centerX(), show.centerY(), pw, pw * 1.56f, 255)
        centred(canvas, "PAINT: ${paint.name}", paint.glow, w * 0.034f, w, h * 0.615f)
        GridRunnerData.paints.forEachIndexed { i, p ->
            val cx = w * SWATCH_X + i * w * SWATCH_STEP
            fill.color = p.swatch
            canvas.drawCircle(cx, h * SWATCH_Y, w * 0.042f, fill)
            if (i == paintIndex) {
                stroke.color = WHITE
                stroke.strokeWidth = 6f * u
                canvas.drawCircle(cx, h * SWATCH_Y, w * 0.042f + 6f * u, stroke)
            }
        }
        bold.color = 0xFFCBD5E1.toInt()
        bold.textSize = w * 0.032f
        canvas.drawText("◀", w * 0.12f, h * SWATCH_Y + 10f * u, bold)
        canvas.drawText("▶", w * 0.88f, h * SWATCH_Y + 10f * u, bold)
        rect.set(w * 0.13f, h * LAUNCH_TOP, w * 0.87f, h * LAUNCH_BOTTOM)
        fill.color = 0xFF00E5FF.toInt()
        canvas.drawRoundRect(rect, 26f * u, 26f * u, fill)
        centred(canvas, "ENTER OR SPACE TO LAUNCH", INK, w * 0.034f, w, rect.centerY() + 11f * u)
        centred(
            canvas,
            String.format(Locale.US, "BEST: %.2f KM   ·   WALLET: %d CR", progress.bestKm, progress.wallet),
            0xFFFFD166.toInt(),
            w * 0.027f,
            w,
            h * 0.918f,
        )
    }

    companion object {
        /** The board width the uploaded game's pixel sizes were tuned at. */
        private const val BASE = 720f
        private const val RGB = 0x00FFFFFF
        private const val WHITE = -1
        private val INK = 0xFF060A15.toInt()
        private val SCRIM = 0xC8060A15.toInt()
        private val DECK_FILL = intArrayOf(0x6600E5FF, 0x6600F5D4, 0x66C77DFF)

        /** Touch areas, as fractions of the board: the deck's buttons, the garage's swatches and launch button. */
        const val DECK_TOP = 0.885f
        val DECK_X = floatArrayOf(0.048f, 0.356f, 0.664f)
        const val DECK_W = 0.288f
        const val SWATCH_X = 0.235f
        const val SWATCH_STEP = 0.132f
        const val SWATCH_Y = 0.69f
        const val LAUNCH_TOP = 0.78f
        const val LAUNCH_BOTTOM = 0.875f
    }
}
