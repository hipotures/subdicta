package io.github.hipotures.subdicta.dictate

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import io.github.hipotures.subdicta.SubdictaApp.Companion.TAG

/**
 * Live dictation into [text]: Android's SpeechRecognizer with partial
 * results, in [language]. Typing by hand stops it, so it never overwrites an
 * edit. Main thread only.
 */
class Dictation(private val context: Context, languages: List<String>) {
    val languages = languages.ifEmpty { listOf("pl-PL") }
    var language by mutableStateOf(this.languages.first())
        private set
    var text by mutableStateOf(TextFieldValue(""))
        private set
    var status by mutableStateOf("")
        private set
    var listening by mutableStateOf(false)
        private set

    /** The language of the last recognised words (what goes into the file). */
    var usedLanguage: String? = null
        private set

    private var recognizer: SpeechRecognizer? = null

    /** The text before the utterance being recognised; partial results are appended to it. */
    private var committed = ""

    fun edit(value: TextFieldValue) {
        if (value.text != text.text && listening) stop("Editing by hand.")
        text = value
    }

    fun nextLanguage() {
        language = languages[(languages.indexOf(language) + 1) % languages.size]
        if (listening) start() else status = "Language: $language"
    }

    fun toggle() = if (listening) stop("Stopped.") else start()

    fun start() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            status = "Speech recognition unavailable — type instead."
            return
        }
        committed = text.text
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(listener)
            startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName),
            )
        }
        listening = true
        status = "Starting the microphone…"
    }

    fun stop(message: String) {
        listening = false
        recognizer?.cancel()
        status = message
    }

    fun destroy() {
        listening = false
        recognizer?.destroy()
        recognizer = null
    }

    private fun show(value: String) {
        text = TextFieldValue(value, TextRange(value.length))
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            status = "Listening… ($language)"
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            status = "Processing…"
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (listening) best(partialResults)?.let { show(join(committed, it)) }
        }

        override fun onResults(results: Bundle?) {
            if (!listening) return
            best(results)?.let {
                show(join(committed, it))
                usedLanguage = language
            }
            committed = text.text
            listening = false
            status = "Done — Save, or Mic to add more."
        }

        override fun onError(error: Int) {
            Log.w(TAG, "speech recognizer error $error")
            if (!listening) return
            listening = false
            status = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Heard nothing — Mic to try again."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "No microphone permission."
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                    "Language $language not available for speech recognition."
                else -> "Recognition error ($error)."
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun best(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }

    private fun join(before: String, spoken: String): String =
        if (before.isBlank()) spoken else before.trimEnd() + " " + spoken
}
