package com.cinecam.app

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/** All models are bundled in the APK -> works fully offline, free forever. */
object AiEngine {
    val scanner by lazy { BarcodeScanning.getClient() }

    val faces by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .build()
        )
    }

    private val labeler by lazy { ImageLabeling.getClient(ImageLabelerOptions.DEFAULT_OPTIONS) }
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val segmenter by lazy {
        Segmentation.getClient(
            SelfieSegmenterOptions.Builder()
                .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                .build()
        )
    }

    /** Scene recognition + text (OCR). Callback runs on the main thread. */
    fun analyze(bmp: Bitmap, textOnly: Boolean, cb: (String) -> Unit) {
        val img = InputImage.fromBitmap(bmp, 0)
        if (textOnly) {
            recognizer.process(img)
                .addOnSuccessListener { cb(if (it.text.isBlank()) "No text found. Point at some text and try again." else "📝 ${it.text}") }
                .addOnFailureListener { cb("Text recognition failed: ${it.message}") }
            return
        }
        labeler.process(img)
            .addOnSuccessListener { labels ->
                val sb = StringBuilder("🧠 Scene: ")
                sb.append(labels.take(6).joinToString(", ") { "${it.text} ${(it.confidence * 100).toInt()}%" })
                recognizer.process(img)
                    .addOnSuccessListener { t ->
                        if (t.text.isNotBlank()) sb.append("\n\n📝 ").append(t.text)
                        cb(sb.toString())
                    }
                    .addOnFailureListener { cb(sb.toString()) }
            }
            .addOnFailureListener { cb("AI scene analysis failed: ${it.message}") }
    }

    /** Portrait mode: AI person segmentation + blurred background. Call from a background thread. */
    fun portraitBlur(src: Bitmap): Bitmap {
        val scale = 1600f / maxOf(src.width, src.height)
        val work = if (scale < 1f)
            Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true)
        else src.copy(Bitmap.Config.ARGB_8888, true)

        val mask = Tasks.await(segmenter.process(InputImage.fromBitmap(work, 0)))
        val mw = mask.width
        val mh = mask.height
        val buf = mask.buffer

        val w = work.width
        val h = work.height
        val small = Bitmap.createScaledBitmap(work, maxOf(w / 18, 2), maxOf(h / 18, 2), true)
        val blurred = Bitmap.createScaledBitmap(small, w, h, true)

        val fg = IntArray(w * h)
        val bg = IntArray(w * h)
        work.getPixels(fg, 0, w, 0, 0, w, h)
        blurred.getPixels(bg, 0, w, 0, 0, w, h)

        for (y in 0 until h) {
            val my = y * mh / h
            for (x in 0 until w) {
                val mx = x * mw / w
                var a = buf.getFloat((my * mw + mx) * 4)
                a = ((a - 0.3f) / 0.4f).coerceIn(0f, 1f)
                val i = y * w + x
                val f = fg[i]
                val b = bg[i]
                val r = ((f shr 16 and 0xFF) * a + (b shr 16 and 0xFF) * (1 - a)).toInt()
                val g = ((f shr 8 and 0xFF) * a + (b shr 8 and 0xFF) * (1 - a)).toInt()
                val bl = ((f and 0xFF) * a + (b and 0xFF) * (1 - a)).toInt()
                fg[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(fg, 0, w, 0, 0, w, h)
        return out
    }
}
