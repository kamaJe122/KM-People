package com.kamaje122.kmpeople.core

import android.content.Context
import android.speech.tts.TextToSpeech
import com.kamaje122.kmpeople.ui.common.toast
import java.util.Locale

/** 把一句話唸出來，用手機內建的語音。 */
object Speaker {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var next = ""

    fun say(c: Context, text: String) {
        val t = tts
        if (t != null && ready) { if (t.isSpeaking) t.stop() else t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "km"); return }
        next = text; if (t != null) return
        val app = c.applicationContext
        tts = TextToSpeech(app) { status ->
            if (status != TextToSpeech.SUCCESS) { tts = null; toast(app, "這支手機沒有可以唸字的語音"); return@TextToSpeech }
            ready = true; tts?.let { if (it.setLanguage(Locale.TAIWAN) < 0) it.setLanguage(Locale.CHINESE); it.speak(next, TextToSpeech.QUEUE_FLUSH, null, "km") }
        }
    }

    fun stop() { runCatching { tts?.stop() } }

    /** 網址和表情符號唸出來很吵 */
    fun script(who: String, text: String): String = "$who 說：" + text.replace(Regex("https?://\\S+"), "一個連結").filter { it.isLetterOrDigit() || it.isWhitespace() || it in "，。！？、：；,.!?:/-（）()「」%\$" }.trim().ifEmpty { "一個貼圖" }.take(600)
}
