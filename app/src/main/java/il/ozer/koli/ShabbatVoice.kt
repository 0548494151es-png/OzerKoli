package il.ozer.koli

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** הכרזות קוליות לפני כניסת שבת. לא משנות את עוצמת הקול, ושותקות במצב רטט או שקט. */
object ShabbatVoice {
    private const val REQ_BASE = 9010

    // דקות לפני כניסת שבת, והנוסח
    private val LIST = listOf(
        120 to "בעוד שעתיים כניסת שבת קודש",
        90 to "בעוד שעה וחצי כניסת שבת קודש",
        60 to "בעוד שעה כניסת שבת קודש",
        45 to "בעוד שלושת רבעי שעה כניסת שבת קודש",
        30 to "בעוד חצי שעה כניסת שבת קודש",
        20 to "בעוד עשרים דקות כניסת שבת קודש",
        10 to "בעוד עשר דקות כניסת שבת קודש, שבת שלום"
    )

    fun enabled(c: Context) = Store.bool(c, "shabbat_say", true)

    fun schedule(c: Context, candle: Long) {
        LIST.forEachIndexed { i, (min, text) ->
            val req = REQ_BASE + i
            Scheduler.cancel(c, req, "shabbat_say")
            val at = candle - min * 60_000L
            if (enabled(c) && at > System.currentTimeMillis())
                Scheduler.set(c, req, at, "shabbat_say", req, text)
        }
    }

    fun sample() = LIST.last().second

    /** done נקרא תמיד, גם כשלא הושמע כלום. */
    fun speak(c: Context, text: String, done: () -> Unit = {}) {
        val app = c.applicationContext
        val am = app.getSystemService(AudioManager::class.java)
        if (am.ringerMode != AudioManager.RINGER_MODE_NORMAL) {
            Elog.add(app, "הכרזת שבת לא הושמעה: הטלפון על רטט או שקט")
            done()
            return
        }
        val main = Handler(Looper.getMainLooper())
        var tts: TextToSpeech? = null
        var finished = false
        fun end() {
            if (finished) return
            finished = true
            tts?.shutdown()
            done()
        }
        tts = TextToSpeech(app) { status ->
            main.post {
                val t = tts
                val lang = if (status == TextToSpeech.SUCCESS) t?.setLanguage(Locale("he", "IL")) else null
                if (t == null || lang == null || lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                    Elog.add(app, "הכרזת שבת לא הושמעה: אין קול בעברית בטלפון")
                    end()
                } else {
                    t.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) { main.post { end() } }
                        @Deprecated("Deprecated in Java")
                        override fun onError(id: String?) { main.post { end() } }
                    })
                    if (t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "shabbat") != TextToSpeech.SUCCESS) end()
                }
            }
        }
        // רשת ביטחון: משחררים את ההתראה לפני שהמערכת קוטעת אותה
        main.postDelayed({ end() }, 9500)
    }
}
