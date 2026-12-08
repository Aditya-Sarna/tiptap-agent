package club.tiptap.agent

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Spoken replies. Speech input lives in MainActivity because SpeechRecognizer needs the main thread. */
object Voice {
    private var tts: TextToSpeech? = null
    private var ready = false

    fun init(context: Context) {
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) tts?.language = Locale("en", "IN")
        }
    }

    fun say(text: String) {
        if (ready) tts?.speak(text, TextToSpeech.QUEUE_ADD, null, text.hashCode().toString())
    }
}
