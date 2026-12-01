package io.github.hipotures.subdicta.dictate

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.ParcelFileDescriptor
import java.io.IOException

/**
 * Subdicta's own microphone, streamed as raw PCM into a pipe that the
 * recognizer reads ([android.speech.RecognizerIntent.EXTRA_AUDIO_SOURCE]).
 * The recognizer then never opens or closes the mic itself, so it plays no
 * start/stop click at pauses, and the session lasts until [finish].
 */
class Microphone {
    /** The read end, for the recognizer. */
    val source: ParcelFileDescriptor
    private val sink: ParcelFileDescriptor

    init {
        val pipe = ParcelFileDescriptor.createPipe()
        source = pipe[0]
        sink = pipe[1]
    }

    @Volatile private var running = true

    @SuppressLint("MissingPermission") // checked before dictation starts
    private val record = AudioRecord(
        MediaRecorder.AudioSource.VOICE_RECOGNITION,
        RATE,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
        maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE),
    )

    private val thread = Thread({
        try {
            ParcelFileDescriptor.AutoCloseOutputStream(sink).use { out ->
                val buf = ByteArray(RATE / 10 * 2) // 100 ms
                record.startRecording()
                while (running) {
                    val n = record.read(buf, 0, buf.size)
                    if (n < 0) break
                    if (n > 0) out.write(buf, 0, n)
                }
            }
        } catch (_: IOException) {
            // The recognizer closed its end.
        } finally {
            runCatching { record.stop() }
            record.release()
        }
    }, "subdicta-mic")

    fun start() = thread.start()

    /** Ends the audio; the recognizer finishes the last sentence and ends the session. */
    fun finish() {
        running = false
    }

    /** Ends everything, also our copy of the read end. */
    fun close() {
        running = false
        runCatching { source.close() }
    }

    companion object {
        const val RATE = 16_000
    }
}
