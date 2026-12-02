package org.sableos.games

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

private const val GR_PREFS = "sable_gridrunner"
private const val GR_NANOS = 1_000_000_000f

private fun loadGrProgress(c: Context): GrProgress {
    val p = c.getSharedPreferences(GR_PREFS, Context.MODE_PRIVATE)
    return GrProgress(p.getInt("wallet", 0), p.getFloat("best_km", 0f), p.getInt("paint", 0).coerceIn(0, GridRunnerData.paints.lastIndex))
}

private fun saveGrProgress(
    c: Context,
    g: GrProgress,
) = c
    .getSharedPreferences(GR_PREFS, Context.MODE_PRIVATE)
    .edit()
    .putInt("wallet", g.wallet)
    .putFloat("best_km", g.bestKm)
    .putInt("paint", g.paint)
    .apply()

/** W or S (or the trackpad up and down) held: surge or brake until the key-up, or until it stops repeating. */
private class GrThrottle {
    private var dir = 0f
    private var at = 0L

    fun press(
        d: Float,
        now: Long,
    ) {
        dir = d
        at = now
    }

    fun release() {
        dir = 0f
    }

    fun value(now: Long): Float = if (dir != 0f && now - at < HOLD_MS) dir else 0f

    companion object {
        /** A held key repeats well inside this; a lost key-up stops the surge after it. */
        const val HOLD_MS = 650L
    }
}

/**
 * Grid Runner: Overdrive inside the shell: the garage (pick a paint, launch), the run and the crash panel, all drawn
 * by [GrRenderer] on one square board. The shell's title menu, How to play, Controls and pause menu replace the
 * uploaded game's own menus; its Vibration option turns [GrFeedback] on and off.
 */
@Composable
internal fun GridRunnerScreen() {
    val context = LocalContext.current
    val shell = LocalGameShell.current
    val host = LocalGameKeyHost.current
    val profile = LocalDeviceProfile.current
    val controls = GameCatalog.gridRunner.controls.first()
    val keys = LocalKeyBindings.current(controls)
    val bound = BoundKeys(controls, keys)
    val renderer = remember { GrRenderer(context) }
    val feedback = remember { GrFeedback(context) }
    feedback.on = (shell?.option ?: 0) == 0
    val throttle = remember { GrThrottle() }
    var progress by remember { mutableStateOf(loadGrProgress(context)) }
    var run by remember { mutableStateOf<GrRun?>(null) }
    var banked by remember { mutableStateOf(false) }
    var frame by remember { mutableIntStateOf(0) }
    var idle by remember { mutableFloatStateOf(0f) }
    val suspended = shell?.suspended == true

    fun start() {
        throttle.release()
        banked = false
        run = GrRun(seed = System.nanoTime())
    }

    fun toGarage() {
        throttle.release()
        run = null
    }

    fun setPaint(i: Int) {
        val n = GridRunnerData.paints.size
        progress = progress.copy(paint = (i % n + n) % n)
        saveGrProgress(context, progress)
    }

    fun bank(r: GrRun) {
        if (banked || r.phase != GrPhase.Crashed) return
        banked = true
        progress = progress.bank(r.credits, r.km)
        saveGrProgress(context, progress)
    }

    fun nowMs() = System.nanoTime() / 1_000_000L

    fun garageKey(
        cmd: GameCommand,
        first: Boolean,
    ): Boolean {
        when {
            cmd is GameCommand.Move && cmd.dx != 0 -> if (first) setPaint(progress.paint + cmd.dx)
            cmd == GameCommand.Primary || cmd == GameCommand.Select -> if (first) start()
            cmd == GameCommand.Pause -> shell?.onPause?.invoke()
            else -> return false
        }
        return true
    }

    fun rideKey(
        r: GrRun,
        cmd: GameCommand,
        first: Boolean,
    ): Boolean {
        when (cmd) {
            is GameCommand.Move -> {
                if (cmd.dx != 0 && first) r.steer(cmd.dx)
                if (cmd.dy != 0) throttle.press(-cmd.dy.toFloat(), nowMs())
            }

            is GameCommand.Digit -> {
                if (first) {
                    when (cmd.value) {
                        1 -> r.setMode(GrMode.Thrust)
                        2 -> r.setMode(GrMode.Shield)
                        3 -> r.jammer()
                    }
                }
            }

            GameCommand.Pause -> if (first) shell?.onPause?.invoke()

            GameCommand.NewGame -> if (first) toGarage()

            else -> return false
        }
        return true
    }

    fun onDown(press: GameKeyPress): Boolean {
        val cmd = GameKeymap.command(GameKind.GridRunner, press, profile, bound) ?: return false
        val first = press.repeatCount == 0
        val r = run ?: return garageKey(cmd, first)
        if (r.phase == GrPhase.Riding) return rideKey(r, cmd, first)
        when (cmd) {
            GameCommand.Primary, GameCommand.Select -> if (first) start()
            GameCommand.NewGame -> toGarage()
            GameCommand.Pause -> shell?.onPause?.invoke()
            else -> return false
        }
        return true
    }

    fun onUp(press: GameKeyPress) {
        val cmd = GameKeymap.command(GameKind.GridRunner, press.copy(repeatCount = 0), profile, bound)
        if (cmd is GameCommand.Move && cmd.dy != 0) throttle.release()
    }

    DisposableEffect(host, profile, bound) {
        host.handler = { onDown(it) }
        host.upHandler = { onUp(it) }
        host.commandHandler = { cmd -> (cmd == GameCommand.NewGame).also { if (it) toGarage() } }
        onDispose {
            host.handler = null
            host.upHandler = null
            host.commandHandler = null
        }
    }
    // A menu on top lets go of the throttle, so the car is not surging when play resumes.
    LaunchedEffect(suspended) { if (suspended) throttle.release() }

    LaunchedEffect(run, suspended) {
        var last = 0L
        while (!suspended) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else ((now - last) / GR_NANOS).coerceAtMost(MAX_DT)
                last = now
                val r = run
                if (r == null) {
                    idle = (idle + dt * IDLE_SCROLL) % 1f
                } else if (dt > 0f) {
                    r.throttle = throttle.value(now / 1_000_000L)
                    r.step(dt)
                    r.events.forEach { feedback.play(it) }
                    r.events.clear()
                    bank(r)
                }
                frame++
            }
        }
    }

    val r = run
    val deckKeys =
        listOf("thrust", "shield", "jammer").map { id ->
            keys.keysFor(id).firstOrNull()?.let { KeyBindings.label(it) } ?: "?"
        }
    GameFrame(
        title = GameCatalog.gridRunner.title,
        subtitle = GameCatalog.gridRunner.tagline,
        statusLabel =
            when {
                r == null -> "Garage"
                r.phase == GrPhase.Crashed -> "Crashed"
                else -> "Stage ${r.stage.index} · ${r.stage.name.lowercase(Locale.US).replaceFirstChar { it.titlecase(Locale.US) }}"
            },
        status =
            if (r == null) {
                String.format(Locale.US, "Best %.2f km", progress.bestKm)
            } else {
                String.format(Locale.US, "%.2f km · %d CR", r.km, r.credits)
            },
        hint = "A D change lanes, W S surge and brake. J Thrust, K Shield, L Jammer. Tap a side of the road to steer.",
        actions = emptyList(),
    ) { side ->
        Box(Modifier.size(side).clipToBounds()) {
            Canvas(
                Modifier
                    .size(side)
                    .pointerInput(r) {
                        detectTapGestures { o ->
                            val x = o.x / size.width
                            val y = o.y / size.height
                            when {
                                r == null -> {
                                    tapGarage(x, y, ::setPaint, ::start)
                                }

                                r.phase == GrPhase.Crashed -> {
                                    start()
                                }

                                y >= GrRenderer.DECK_TOP -> {
                                    when (GrRenderer.DECK_X.indexOfFirst { x >= it && x <= it + GrRenderer.DECK_W }) {
                                        0 -> r.setMode(GrMode.Thrust)
                                        1 -> r.setMode(GrMode.Shield)
                                        2 -> r.jammer()
                                    }
                                }

                                else -> {
                                    r.steer(if (x < 0.5f) -1 else 1)
                                }
                            }
                        }
                    },
            ) {
                if (frame < 0) return@Canvas
                val w = size.width
                drawIntoCanvas { c ->
                    val canvas = c.nativeCanvas
                    if (r == null) {
                        renderer.drawIdle(canvas, w, idle, frame / 60f)
                        renderer.drawGarage(canvas, progress.paint, progress, w)
                    } else {
                        renderer.drawRun(canvas, r, GridRunnerData.paints[progress.paint], deckKeys, w)
                    }
                }
            }
        }
    }
}

/** A tap in the garage: a swatch picks that paint, the launch button starts the run. */
private fun tapGarage(
    x: Float,
    y: Float,
    setPaint: (Int) -> Unit,
    start: () -> Unit,
) {
    val swatchBand = 0.06f
    when {
        y >= GrRenderer.SWATCH_Y - swatchBand && y <= GrRenderer.SWATCH_Y + swatchBand -> {
            val i = ((x - GrRenderer.SWATCH_X + GrRenderer.SWATCH_STEP / 2f) / GrRenderer.SWATCH_STEP).toInt()
            if (i in GridRunnerData.paints.indices) setPaint(i)
        }

        y >= GrRenderer.LAUNCH_TOP && y <= GrRenderer.LAUNCH_BOTTOM -> {
            start()
        }
    }
}

/** A long frame (after a pause) must not throw the car through the traffic. */
private const val MAX_DT = 0.05f

/** How fast the empty road scrolls behind the garage. */
private const val IDLE_SCROLL = 0.45f
