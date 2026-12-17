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

    // כל הכרזה נאמרת פעמיים ברצף. את החלקים מפרידים בשורה חדשה, ו-speak מקריא כל חלק בנפרד.
    private fun twice(base: String, extra: String? = null) =
        (listOf(base, base) + listOfNotNull(extra)).joinToString("\n")

    // דקות לפני כניסת שבת, והנוסח
    private val LIST = listOf(
        120 to twice("בעוד שעתיים כניסת שבת קודש"),
        90 to twice("בעוד שעה וחצי כניסת שבת קודש"),
        60 to twice("בעוד שעה כניסת שבת קודש"),
        45 to twice("בעוד שלושת רבעי שעה כניסת שבת קודש"),
        30 to twice("בעוד חצי שעה כניסת שבת קודש"),
        20 to twice("בעוד עשרים דקות כניסת שבת קודש"),
        10 to twice("בעוד עשר דקות כניסת שבת קודש", "שבת שלום")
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
                        override fun onDone(id: String?) { if (id == "shabbat_last") main.post { end() } }
                        @Deprecated("Deprecated in Java")
                        override fun onError(id: String?) { main.post { end() } }
                    })
                    val parts = text.split("\n").filter { it.isNotBlank() }
                    var ok = true
                    parts.forEachIndexed { i, part ->
                        val last = i == parts.lastIndex
                        val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                        if (t.speak(part, mode, null, if (last) "shabbat_last" else "shabbat_$i") != TextToSpeech.SUCCESS) ok = false
                        // הפסקה קצרה בין החזרות
                        if (!last) t.playSilentUtterance(500, TextToSpeech.QUEUE_ADD, "shabbat_gap_$i")
                    }
                    if (!ok || parts.isEmpty()) end()
                }
            }
        }
        // רשת ביטחון: משחררים את ההתראה לפני שהמערכת קוטעת אותה
        main.postDelayed({ end() }, 9500)
    }
}
