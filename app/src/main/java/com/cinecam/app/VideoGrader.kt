package com.cinecam.app

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.RgbMatrix
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File

/** Bakes a filter's colour grade into a recorded video, fully offline. Must be called on the main thread. */
@OptIn(UnstableApi::class)
object VideoGrader {
    fun grade(ctx: Context, src: Uri, f: Filter, onDone: (File) -> Unit, onError: (String) -> Unit) {
        val matrix = FilterEngine.toRgbMatrix(f.colorMatrix())
        val effect = object : RgbMatrix {
            override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray = matrix
        }
        val item = EditedMediaItem.Builder(MediaItem.fromUri(src))
            .setEffects(Effects(emptyList(), listOf(effect)))
            .build()
        val out = File(ctx.cacheDir, "graded_${System.currentTimeMillis()}.mp4")
        val transformer = Transformer.Builder(ctx)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    onDone(out)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    onError(exportException.message ?: "unknown error")
                }
            })
            .build()
        transformer.start(item, out.absolutePath)
    }
}
