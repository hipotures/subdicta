package io.github.hipotures.subdicta.capture

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.CompletableFuture

/** On-device OCR (ML Kit, Latin script, bundled model: no network). */
object Ocr {
    data class Result(val text: String?, val engine: String)

    const val ENGINE = "mlkit-text-recognition-latin"

    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    fun recognize(bitmap: Bitmap): CompletableFuture<Result?> {
        val out = CompletableFuture<Result?>()
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { out.complete(Result(it.text.trim().takeIf(String::isNotEmpty), ENGINE)) }
            .addOnFailureListener { out.complete(null) }
        return out
    }
}
