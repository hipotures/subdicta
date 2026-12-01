package io.github.hipotures.subdicta.dictate

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import io.github.hipotures.subdicta.Perms
import io.github.hipotures.subdicta.subdicta
import java.io.File

/**
 * The dictation dialog. An Activity (not an overlay) because Android only lets
 * a visible app use the microphone. Starts listening at once (pl-PL, partial
 * results shown live); the text can be corrected by hand. "Zapisz" / Enter
 * writes it into the screenshot and closes; "Anuluj" / a tap outside closes
 * without touching the file.
 */
class DictateActivity : Activity() {
    private lateinit var path: String
    private lateinit var field: EditText
    private lateinit var status: TextView
    private lateinit var micButton: Button
    private var recognizer: SpeechRecognizer? = null
    private var listening = false

    /** The text before the utterance being recognised; partial results are appended to it. */
    private var committed = ""

    /** True while the code (not the user) changes [field]. */
    private var programmatic = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        path = intent.getStringExtra(EXTRA_PATH) ?: return finish()
        setFinishOnTouchOutside(true)
        setContentView(layout())
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        window.setGravity(Gravity.BOTTOM)
        if (Perms.runtime(this, Manifest.permission.RECORD_AUDIO)) {
            startListening()
        } else {
            status.text = "Brak uprawnienia do mikrofonu — wpisz opis ręcznie."
        }
    }

    override fun onDestroy() {
        recognizer?.destroy()
        recognizer = null
        super.onDestroy()
    }

    private fun layout(): LinearLayout {
        val pad = dp(16)
        status = TextView(this).apply { text = File(path).name }
        field = EditText(this).apply {
            hint = "Po co ten screenshot?"
            // Single logical line (Enter = save) that still wraps visually.
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setHorizontallyScrolling(false)
            maxLines = 6
            imeOptions = EditorInfo.IME_ACTION_DONE
            setOnEditorActionListener { _, action, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
                if (action == EditorInfo.IME_ACTION_DONE || enter) {
                    save()
                    true
                } else {
                    false
                }
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    // The user is typing: stop dictation so it does not overwrite the edit.
                    if (!programmatic && listening) stopListening("Edycja ręczna.")
                }
            })
        }
        micButton = Button(this).apply {
            text = "🎤"
            setOnClickListener { if (listening) stopListening("Zatrzymano.") else startListening() }
        }
        val cancel = Button(this).apply {
            text = "Anuluj"
            setOnClickListener { close() }
        }
        val save = Button(this).apply {
            text = "Zapisz"
            setOnClickListener { save() }
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            addView(micButton)
            addView(cancel)
            addView(save)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad / 2)
            addView(status)
            addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "Rozpoznawanie mowy niedostępne — wpisz opis ręcznie."
            return
        }
        committed = field.text.toString()
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(listener)
            startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName),
            )
        }
        listening = true
        status.text = "Uruchamiam mikrofon…"
    }

    private fun stopListening(message: String) {
        listening = false
        recognizer?.cancel()
        status.text = message
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            status.text = "Słucham… ($LANGUAGE)"
        }

        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            status.text = "Przetwarzam…"
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (listening) best(partialResults)?.let { show(join(committed, it)) }
        }

        override fun onResults(results: Bundle?) {
            if (!listening) return
            best(results)?.let { show(join(committed, it)) }
            committed = field.text.toString()
            listening = false
            status.text = "Gotowe — Zapisz / Enter, albo 🎤 żeby dodać więcej."
        }

        override fun onError(error: Int) {
            if (!listening) return
            listening = false
            status.text = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Nic nie usłyszałem — 🎤 aby spróbować ponownie."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Brak uprawnienia do mikrofonu."
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Język $LANGUAGE niedostępny w rozpoznawaniu mowy."
                else -> "Błąd rozpoznawania ($error)."
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun best(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }

    private fun join(before: String, spoken: String): String =
        if (before.isBlank()) spoken else before.trimEnd() + " " + spoken

    private fun show(text: String) {
        programmatic = true
        field.setText(text)
        field.setSelection(text.length)
        programmatic = false
    }

    private fun save() {
        val text = field.text.toString().trim()
        if (text.isNotEmpty()) subdicta.saveDescription(path, text)
        close()
    }

    private fun close() {
        listening = false
        recognizer?.cancel()
        finishAndRemoveTask()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val EXTRA_PATH = "path"
        private const val LANGUAGE = "pl-PL"

        fun start(context: Context, path: String) {
            context.startActivity(
                Intent(context, DictateActivity::class.java)
                    .putExtra(EXTRA_PATH, path)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        }
    }
}
