package com.example.data.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

data class VideoMetadata(
    val displayName: String,
    val originalFormat: String,
    val originalSizeBytes: Long,
    val durationMs: Long
)

data class TranscodedVideoResult(
    val outputFileUri: String,
    val originalFormat: String,
    val transcodedFormat: String = "mp4",
    val originalSizeBytes: Long,
    val transcodedSizeBytes: Long,
    val durationMs: Long
)

sealed interface TranscodeState {
    data class InProgress(val progressPercent: Int, val stageLabel: String) : TranscodeState
    data class Completed(val result: TranscodedVideoResult) : TranscodeState
    data class Failed(val message: String) : TranscodeState
}

class VideoTranscoder(private val context: Context) {

    fun inspectVideo(uri: Uri): VideoMetadata {
        val resolver = context.contentResolver
        var fileName = "video.mp4"
        var fileSize = 0L

        resolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst()) {
                if (nameIdx >= 0) fileName = cursor.getString(nameIdx) ?: fileName
                if (sizeIdx >= 0) fileSize = cursor.getLong(sizeIdx)
            }
        }

        val extFromName = fileName.substringAfterLast('.', "").lowercase()
        val mimeExt = resolver.getType(uri)?.substringAfterLast('/')?.lowercase() ?: ""
        val originalFormat = when {
            extFromName.isNotBlank() && extFromName.length <= 10 -> extFromName
            mimeExt.isNotBlank() -> mimeExt.take(10)
            else -> "mp4"
        }

        var durationMs = 0L
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            durationMs = durStr?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            durationMs = 0L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }

        return VideoMetadata(
            displayName = fileName,
            originalFormat = originalFormat,
            originalSizeBytes = fileSize,
            durationMs = durationMs
        )
    }

    @OptIn(UnstableApi::class)
    fun transcodeToMp4(inputUri: Uri): Flow<TranscodeState> = channelFlow {
        val meta = withContext(Dispatchers.IO) { inspectVideo(inputUri) }
        send(TranscodeState.InProgress(5, "Inspecting ${meta.originalFormat.uppercase()} stream..."))

        val outDir = File(context.filesDir, "videos").apply { mkdirs() }
        val outFile = File(outDir, "clip_${UUID.randomUUID()}.mp4")

        val mediaItem = MediaItem.fromUri(inputUri)
        val scaleEffect = Presentation.createForHeight(720)
        val editedMediaItem = EditedMediaItem.Builder(mediaItem)
            .setEffects(Effects(emptyList(), listOf(scaleEffect)))
            .build()

        var transformerRef: Transformer? = null
        try {
            val exportResult = withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    val transformer = Transformer.Builder(context)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(
                                composition: Composition,
                                exportResult: ExportResult
                            ) {
                                if (cont.isActive) cont.resume(exportResult)
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException
                            ) {
                                if (cont.isActive) cont.resumeWithException(exportException)
                            }
                        })
                        .build()

                    transformerRef = transformer
                    transformer.start(editedMediaItem, outFile.absolutePath)

                    cont.invokeOnCancellation {
                        transformer.cancel()
                        if (outFile.exists()) outFile.delete()
                    }

                    // Poll progress cleanly on main looper
                    val progressHolder = ProgressHolder()
                    val handler = android.os.Handler(android.os.Looper.getMainLooper())
                    val poller = object : Runnable {
                        override fun run() {
                            if (!cont.isActive) return
                            val state = transformer.getProgress(progressHolder)
                            if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                                val pct = progressHolder.progress.coerceIn(10, 95)
                                trySend(
                                    TranscodeState.InProgress(
                                        pct,
                                        "Transcoding ${meta.originalFormat.uppercase()} -> H.264 MP4 ($pct%)"
                                    )
                                )
                            }
                            if (cont.isActive) {
                                handler.postDelayed(this, 200L)
                            }
                        }
                    }
                    handler.post(poller)
                }
            }

            val finalSize = withContext(Dispatchers.IO) {
                if (outFile.exists()) outFile.length() else exportResult.fileSizeBytes
            }
            val finalDuration = meta.durationMs

            send(
                TranscodeState.Completed(
                    TranscodedVideoResult(
                        outputFileUri = Uri.fromFile(outFile).toString(),
                        originalFormat = meta.originalFormat,
                        transcodedFormat = "mp4",
                        originalSizeBytes = meta.originalSizeBytes,
                        transcodedSizeBytes = finalSize,
                        durationMs = finalDuration
                    )
                )
            )
        } catch (e: Exception) {
            transformerRef?.cancel()
            if (outFile.exists()) outFile.delete()
            send(
                TranscodeState.Failed(
                    e.localizedMessage ?: "Transcoding failed for ${meta.originalFormat.uppercase()}"
                )
            )
        }
    }
}
