package app.hesba

import android.content.Context
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import java.util.Locale

object Alerts {
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    fun sample(ctx: Context, mode: String) {
        beep(ctx)
        if (mode == "vibrate") vibrate(ctx)
    }

    fun fire(ctx: Context, c: Cfg, speech: String) {
        if (!c.b("alert.on", true)) return
        beep(ctx)
        if (c.s("alert.mode", "sound") == "vibrate") vibrate(ctx)
        if (c.b("alert.speak", false)) speak(ctx, speech)
    }

    private fun beep(ctx: Context) {
        try {
            RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)).play()
        } catch (_: Exception) {}
    }

    private fun vibrate(ctx: Context) {
        try {
            val v: Vibrator = if (Build.VERSION.SDK_INT >= 31)
                (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            else ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            v.vibrate(VibrationEffect.createOneShot(350, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {}
    }

    private fun speak(ctx: Context, text: String) {
        val t = tts
        if (t == null) {
            tts = TextToSpeech(ctx.applicationContext) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    tts?.language = Locale("ar")
                    tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "hesba")
                }
            }
        } else if (ttsReady) {
            t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "hesba")
        }
    }
}
