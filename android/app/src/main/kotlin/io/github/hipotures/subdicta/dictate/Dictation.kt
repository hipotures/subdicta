package io.github.hipotures.subdicta.dictate

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
 * results, in [language]. The recognizer ends an utterance at every pause, so
 * while [listening] it is restarted at once and the next words are appended.
 * It never ends by itself: only Pause, Save or typing by hand stop it.
 * Main thread only.
 */
class Dictation(private val context: Context, languages: List<String>, private val onDevice: Boolean) {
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

    /** Recognizer failures in a row (silence does not count). */
    private var failures = 0

    fun edit(value: TextFieldValue) {
        if (value.text != text.text && listening) stop("Editing by hand.")
        text = value
    }

    /** Text already there (said before a long screenshot); dictation goes on after it. */
    fun prefill(value: String) {
        if (value.isNotEmpty()) show(value)
    }

    fun nextLanguage() {
        language = languages[(languages.indexOf(language) + 1) % languages.size]
        if (listening) start() else status = "Language: $language"
    }

    /** Pause keeps what was said, including the sentence in progress; Resume goes on. */
    fun toggle() = if (listening) stop("Paused — Resume to go on.", flush = true) else start()

    fun start() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            status = "Speech recognition unavailable — type instead."
            return
        }
        failures = 0
        recognizer?.destroy()
        recognizer = create().apply { setRecognitionListener(listener) }
        listening = true
        status = "Starting the microphone…"
        listen()
    }

    /** On-device (offline, punctuates) if chosen and present, else the default service. */
    private fun create(): SpeechRecognizer =
        if (onDevice && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        else SpeechRecognizer.createSpeechRecognizer(context)

    /**
     * On the phone's own recognizer: Subdicta feeds its own [Microphone] into
     * one segmented session; sentences come in [RecognitionListener.onSegmentResults]
     * and pauses end nothing (no clicks, no restarts, no lost words). If the
     * recognizer refuses that, it falls back to one utterance at a time, like
     * the online service.
     */
    private var ownMic = onDevice && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    private var mic: Microphone? = null

    /** Something was recognised in the current session (so the own mic works). */
    private var recognised = false

    /** One session (own mic) or one utterance; called again after each while [listening]. */
    private fun listen() {
        committed = text.text
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                // Punctuation and capitals, where the recognizer and language support it.
                .putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
                // Hints only; many recognizers ignore them, hence the restarts.
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 4_000L)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3_000L)
        mic?.close()
        mic = null
        if (ownMic) {
            val m = Microphone()
            mic = m
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, m.source)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, Microphone.RATE)
                .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            m.start()
        }
        recognised = false
        recognizer?.startListening(intent)
    }

    /**
     * Stops listening. With [flush] the sentence being spoken is still
     * recognised and appended (Pause); without it, it is dropped (typing by
     * hand, which must not be overwritten).
     */
    fun stop(message: String, flush: Boolean = false) {
        listening = false
        flushing = flush
        if (flush) {
            // Own mic: ending the audio makes the recognizer finish the last sentence.
            mic?.finish() ?: recognizer?.stopListening()
        } else {
            recognizer?.cancel()
            mic?.close()
            mic = null
        }
        status = message
    }

    /** After Pause: the last sentence may still arrive and is kept. */
    private var flushing = false

    private fun accepting() = listening || flushing

    /** A finished sentence (segment or utterance): appended for good. */
    private fun commit(heard: String) {
        show(join(committed, heard))
        committed = text.text
        usedLanguage = language
        failures = 0
        recognised = true
    }

    fun destroy() {
        listening = false
        main.removeCallbacksAndMessages(null)
        mic?.close()
        mic = null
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

        override fun onEndOfSpeech() = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            if (listening) best(partialResults)?.let { show(join(committed, it)) }
        }

        override fun onResults(results: Bundle?) {
            if (!accepting()) return
            best(results)?.let(::commit)
            flushing = false
            if (listening) again()
        }

        override fun onSegmentResults(segmentResults: Bundle) {
            if (accepting()) best(segmentResults)?.let(::commit)
        }

        override fun onEndOfSegmentedSession() {
            flushing = false
            // Ended by the recognizer (session length, or it gave up): go on.
            if (listening) again(fresh = true)
        }

        override fun onError(error: Int) {
            Log.i(TAG, "speech recognizer error $error (listening=$listening, failures=$failures)")
            flushing = false
            if (!listening) return
            if (ownMic && !recognised && error !in setOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)) {
                Log.i(TAG, "recognizer refused Subdicta's audio ($error); it opens the mic itself from now on")
                ownMic = false
                return again(RETRY_MS, fresh = true)
            }
            when (error) {
                // A pause with nothing said: keep listening, as long as it takes.
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> return again(fresh = true)
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> Unit
                // Anything else (busy, disconnected, client, network…): a new
                // recognizer after a moment; give up only if it keeps failing.
                else -> if (++failures < MAX_FAILURES) return again(RETRY_MS, fresh = true)
            }
            listening = false
            status = when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "No microphone permission."
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                    if (onDevice) "No $language pack on the phone — download it in Subdicta's settings."
                    else "Language $language not available for speech recognition."
                else -> "Recognition error ($error)."
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    /** The next utterance; [fresh] replaces the recognizer (after an error it may not start again). */
    private fun again(delayMs: Long = 0, fresh: Boolean = false) {
        status = "Listening… ($language)"
        val go = {
            if (listening) {
                if (fresh) {
                    recognizer?.destroy()
                    recognizer = create().apply { setRecognitionListener(listener) }
                }
                listen()
            }
        }
        if (delayMs == 0L) go() else main.postDelayed(go, delayMs)
    }

    private fun best(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }

    private fun join(before: String, spoken: String): String =
        if (before.isBlank()) spoken else before.trimEnd() + " " + spoken

    private val main = Handler(Looper.getMainLooper())

    private companion object {
        const val RETRY_MS = 500L
        const val MAX_FAILURES = 10
    }
}
