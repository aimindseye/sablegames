package org.sableos.games

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * Grid Runner: Overdrive's vibration: a short tick for a lane change, double pulses for a near miss, a gate and the
 * Jammer, a thud for a shield hit or a crash. Strong pulses, tuned on phones with a plain (ERM) vibration motor.
 * It needs the VIBRATE permission, which only the Grid Runner and Tartarus Breach apps declare, is skipped where
 * that is missing, and can be turned off from the title menu.
 */
internal class GrFeedback(
    context: Context,
) {
    var on = true

    private val vibrator: Vibrator? =
        if (context.checkSelfPermission(android.Manifest.permission.VIBRATE) == PackageManager.PERMISSION_GRANTED) {
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } else {
            null
        }

    @SuppressLint("MissingPermission")
    fun play(e: GrEvent) {
        val v = vibrator ?: return
        if (!on || !v.hasVibrator()) return
        val amp = if (v.hasAmplitudeControl()) MAX_AMP else VibrationEffect.DEFAULT_AMPLITUDE
        val effect =
            when (e) {
                GrEvent.Lane -> VibrationEffect.createOneShot(LANE_MS, amp)
                GrEvent.Mode -> VibrationEffect.createOneShot(MODE_MS, amp)
                GrEvent.Shield, GrEvent.Crash -> VibrationEffect.createOneShot(THUD_MS, amp)
                GrEvent.NearMiss -> pulse(longArrayOf(0, 45, 35, 65), amp)
                GrEvent.Gate -> pulse(longArrayOf(0, 75, 50, 110), amp)
                GrEvent.Jammer -> pulse(longArrayOf(0, 65, 45, 95), amp)
            }
        v.cancel()
        v.vibrate(effect)
    }

    private fun pulse(
        timings: LongArray,
        amp: Int,
    ): VibrationEffect = VibrationEffect.createWaveform(timings, intArrayOf(0, amp, 0, amp), -1)

    private companion object {
        const val MAX_AMP = 255
        const val LANE_MS = 55L
        const val MODE_MS = 80L
        const val THUD_MS = 130L
    }
}
