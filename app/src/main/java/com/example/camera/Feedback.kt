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
    enum class Cue(val sound: Int, val millis: Long, val strength: Int) {
        SHUTTER(R.raw.shutter, 35, 200),
        TAP(R.raw.tap, 15, 110),
        TICK(R.raw.tick, 8, 70),
        DONE(R.raw.done, 25, 130),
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
        if (soundsOn) sounds[cue]?.let { pool.play(it, 1f, 1f, 1, 0, 1f) }
        val v = vibrator?.takeIf { hapticsOn && it.hasVibrator() } ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createOneShot(cue.millis, cue.strength))
        } else {
            v.vibrate(cue.millis)
        }
    }

    fun release() = pool.release()
}
