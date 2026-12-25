package com.example.cznchaoscoach.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/**
 * Lightweight wrapper around bundled offline ML Kit Text Recognition (Latin).
 * Runs completely offline without Play Services model download wait.
 */
class OcrProcessor {

    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    fun recognizeText(
        bitmap: Bitmap,
        onSuccess: (String) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        val image = InputImage.fromBitmap(bitmap, 0)
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                onSuccess(visionText.text.orEmpty())
            }
            .addOnFailureListener { e ->
                onError(e)
            }
    }

    fun close() {
        runCatching { recognizer.close() }
    }
}
