package com.example.camera

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import com.example.R

/** The app's sounds and vibrations; each can be switched off on its own. */
class Feedback(context: Context) {
    enum class Cue(val sound: Int, val millis: Long, val strength: Int, val volume: Float = 1f) {
        SHUTTER(R.raw.shutter, 35, 210),
        FOCUS(R.raw.focus, 10, 80, 0.45f),
        CLICK(R.raw.click, 10, 90, 0.5f),
        DIAL(R.raw.dial, 6, 60, 0.45f),
        LENS(R.raw.lens, 18, 130, 0.6f),
        SELECT(R.raw.select, 14, 110, 0.55f),
        SWITCH_ON(R.raw.switch_on, 14, 120, 0.55f),
        SWITCH_OFF(R.raw.switch_off, 10, 80, 0.5f),
        PANEL_OPEN(R.raw.panel_open, 10, 80, 0.4f),
        PANEL_CLOSE(R.raw.panel_close, 8, 60, 0.4f),
        SAVED(R.raw.saved, 20, 100, 0.4f),
        ERROR(R.raw.error, 60, 180, 0.7f),
    }

    var soundsOn = true
    var hapticsOn = true

    private val pool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()
    private val sounds = Cue.entries.associateWith { pool.load(context, it.sound, 1) }

    @Suppress("DEPRECATION")
    private val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    @Suppress("DEPRECATION")
    fun play(cue: Cue) {
        if (soundsOn) sounds[cue]?.let { pool.play(it, cue.volume, cue.volume, 1, 0, 1f) }
        val v = vibrator?.takeIf { hapticsOn && it.hasVibrator() } ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createOneShot(cue.millis, cue.strength))
        } else {
            v.vibrate(cue.millis)
        }
    }

    fun release() = pool.release()
}
