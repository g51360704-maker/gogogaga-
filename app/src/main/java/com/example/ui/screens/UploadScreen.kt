package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.data.media.TranscodeState
import com.example.data.media.TranscodedVideoResult
import com.example.data.media.VideoMetadata
import com.example.data.media.VideoTranscoder
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UploadScreen(
    onPublishVideo: (
        videoUrl: String,
        originalFormat: String,
        fileSizeBytes: Long,
        durationMs: Long,
        caption: String,
        hashtags: List<String>,
        onSuccess: () -> Unit
    ) -> Unit,
    onUploadSuccessNavigateToFeed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val transcoder = remember(context) { VideoTranscoder(context) }

    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var selectedMeta by remember { mutableStateOf<VideoMetadata?>(null) }
    var transcodeState by remember { mutableStateOf<TranscodeState?>(null) }
    var transcodedResult by remember { mutableStateOf<TranscodedVideoResult?>(null) }

    var directVideoUrl by remember { mutableStateOf("") }
    var showUrlInput by remember { mutableStateOf(false) }

    var caption by remember { mutableStateOf("") }
    var hashtagsRaw by remember { mutableStateOf("") }
    var isPublishing by remember { mutableStateOf(false) }

    var pendingCaptureUri by remember { mutableStateOf<Uri?>(null) }

    fun handlePickedUri(uri: Uri?) {
        if (uri == null) return
        selectedUri = uri
        showUrlInput = false
        transcodedResult = null
        transcodeState = null
        selectedMeta = transcoder.inspectVideo(uri)
    }

    // 1. Zero-permission Photo Picker (Play Policy compliant)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> handlePickedUri(uri) }

    // 2. Zero-permission SAF File Picker for .mp4, .mov, .avi, .mkv, .webm, etc.
    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> handlePickedUri(uri) }

    // 3. System Camera Video Capture via FileProvider (no CAMERA permission required)
    val captureVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        if (success) {
            handlePickedUri(pendingCaptureUri)
        }
    }

    val parsedHashtags = remember(hashtagsRaw) {
        hashtagsRaw
            .split(Regex("[\\s,]+"))
            .map { it.trim().removePrefix("#") }
            .filter { it.isNotBlank() }
            .distinct()
            .take(10)
            .map { "#$it" }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "อัปโหลดคลิปสั้น",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "รองรับไฟล์วิดีโอทุกฟอร์แมต (.mp4, .mov, .avi, .mkv, .webm) พร้อม Media3 Transcoder แปลงเป็น H.264 MP4 เพื่อการเล่นที่ลื่นไหล",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Source Selection Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "1. เลือกแหล่งที่มาของวิดีโอ",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                )
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("pick_gallery_video_button")
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("คลังวิดีโอ")
                        }

                        OutlinedButton(
                            onClick = {
                                documentPickerLauncher.launch(
                                    arrayOf("video/*", "video/mp4", "video/quicktime", "video/x-msvideo", "video/x-matroska", "video/webm")
                                )
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("pick_any_file_video_button")
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("เลือกไฟล์")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val cacheDir = File(context.cacheDir, "videos").apply { mkdirs() }
                                val videoFile = File(cacheDir, "cap_${UUID.randomUUID()}.mp4")
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    videoFile
                                )
                                pendingCaptureUri = uri
                                captureVideoLauncher.launch(uri)
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("capture_video_button")
                        ) {
                            Icon(Icons.Rounded.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("ถ่ายวิดีโอ")
                        }

                        OutlinedButton(
                            onClick = { showUrlInput = !showUrlInput },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("toggle_url_input_button")
                        ) {
                            Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("ลิงก์ MP4")
                        }
                    }

                    if (showUrlInput) {
                        OutlinedTextField(
                            value = directVideoUrl,
                            onValueChange = { directVideoUrl = it },
                            label = { Text("Direct Video URL (.mp4 / .webm / HLS)") },
                            placeholder = { Text("https://...") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("direct_video_url_input")
                        )
                    }
                }
            }

            // Transcoding Card when a local file is selected
            val meta = selectedMeta
            val uri = selectedUri
            if (meta != null && uri != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Movie,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = meta.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Format: ${meta.originalFormat.uppercase()} • ${formatBytes(meta.originalSizeBytes)} • ${meta.durationMs / 1000}s",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        when (val tState = transcodeState) {
                            is TranscodeState.InProgress -> {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = tState.stageLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                    LinearProgressIndicator(
                                        progress = { tState.progressPercent / 100f },
                                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }

                            is TranscodeState.Completed -> {
                                val res = tState.result
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column {
                                            Text(
                                                text = "Transcoded Ready (${res.originalFormat.uppercase()} → MP4)",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "720p H.264/AAC • ${formatBytes(res.transcodedSizeBytes)}",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            is TranscodeState.Failed -> {
                                Text(
                                    text = tState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            null -> Unit
                        }

                        Button(
                            onClick = {
                                scope.launch {
                                    transcoder.transcodeToMp4(uri).collect { state ->
                                        transcodeState = state
                                        if (state is TranscodeState.Completed) {
                                            transcodedResult = state.result
                                        }
                                    }
                                }
                            },
                            enabled = transcodeState !is TranscodeState.InProgress,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("transcode_mp4_button")
                        ) {
                            Icon(Icons.Rounded.Transform, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (transcodedResult == null) "แปลงไฟล์เป็นมาตรฐาน .MP4" else "แปลงไฟล์ใหม่อีกครั้ง",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }

            // Caption & Hashtags Card
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "2. คำอธิบายคลิปและแฮชแท็ก",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    OutlinedTextField(
                        value = caption,
                        onValueChange = { if (it.length <= 300) caption = it },
                        label = { Text("คำอธิบายคลิป (Caption)") },
                        placeholder = { Text("บอกเล่าเรื่องราวของคลิปนี้...") },
                        minLines = 3,
                        maxLines = 4,
                        supportingText = { Text("${caption.length}/300") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("caption_input")
                    )

                    OutlinedTextField(
                        value = hashtagsRaw,
                        onValueChange = { hashtagsRaw = it },
                        label = { Text("แฮชแท็ก (Hashtags)") },
                        placeholder = { Text("#vlog #thailand #shortclip") },
                        leadingIcon = { Icon(Icons.Rounded.Tag, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("hashtags_input")
                    )

                    if (parsedHashtags.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            parsedHashtags.forEach { tag ->
                                Surface(
                                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        text = tag,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val trimmedUrl = directVideoUrl.trim()
            val canPublishFromTranscode = transcodedResult != null
            val canPublishFromUrl = showUrlInput && (trimmedUrl.startsWith("https://") || trimmedUrl.startsWith("http://"))
            val isReadyToPublish = (canPublishFromTranscode || canPublishFromUrl) && !isPublishing

            Button(
                onClick = {
                    isPublishing = true
                    val res = transcodedResult
                    if (res != null) {
                        onPublishVideo(
                            res.outputFileUri,
                            res.originalFormat,
                            res.transcodedSizeBytes,
                            res.durationMs,
                            caption,
                            parsedHashtags
                        ) {
                            isPublishing = false
                            selectedUri = null
                            selectedMeta = null
                            transcodeState = null
                            transcodedResult = null
                            caption = ""
                            hashtagsRaw = ""
                            onUploadSuccessNavigateToFeed()
                        }
                    } else if (canPublishFromUrl) {
                        val ext = trimmedUrl.substringAfterLast('.', "mp4")
                            .substringBefore('?')
                            .lowercase()
                            .take(10)
                            .ifBlank { "mp4" }
                        onPublishVideo(
                            trimmedUrl,
                            ext,
                            0L,
                            0L,
                            caption,
                            parsedHashtags
                        ) {
                            isPublishing = false
                            directVideoUrl = ""
                            showUrlInput = false
                            caption = ""
                            hashtagsRaw = ""
                            onUploadSuccessNavigateToFeed()
                        }
                    }
                },
                enabled = isReadyToPublish,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("publish_video_button")
            ) {
                if (isPublishing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("กำลังเผยแพร่วิดีโอ...")
                } else {
                    Icon(Icons.Rounded.CloudUpload, contentDescription = null)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (selectedUri != null && transcodedResult == null && !canPublishFromUrl)
                            "กรุณากดแปลงไฟล์ .MP4 ก่อนเผยแพร่"
                        else "เผยแพร่คลิปขึ้นฟีด (Publish)",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    return if (mb >= 1.0) String.format("%.1f MB", mb) else String.format("%.0f KB", kb)
}
