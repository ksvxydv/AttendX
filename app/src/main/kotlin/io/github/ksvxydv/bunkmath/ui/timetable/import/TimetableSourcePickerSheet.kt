package io.github.ksvxydv.bunkmath.ui.timetable

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.ksvxydv.bunkmath.data.ai.AndroidMediaPreprocessor
import io.github.ksvxydv.bunkmath.data.scan.image.DocumentScannerHelper
import io.github.ksvxydv.bunkmath.ui.components.BunkMathIcons
import io.github.ksvxydv.bunkmath.ui.components.CosmicModalBottomSheet
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.obsidianGlass
import io.github.ksvxydv.bunkmath.ui.components.rememberCurrentDarkMix
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

/**
 * Source picker bottom sheet built atop [CosmicModalBottomSheet] for selecting 1–4 timetable
 * screenshots, taking a camera photo, or uploading a multi-page PDF.
 */
@Composable
fun TimetableSourcePickerSheet(
    onDismiss: () -> Unit,
    onSourcesSelected: (uris: List<Uri>, mimeTypes: List<String?>) -> Unit,
) {
    val context = LocalContext.current
    val extColors = BunkMathThemeTokens.colors
    val coroutineScope = rememberCoroutineScope()
    var pendingCameraUriString by rememberSaveable { mutableStateOf<String?>(null) }

    val multiPhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(
            maxItems = AndroidMediaPreprocessor.MAX_FILES_PER_SCAN,
        ),
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            onDismiss()
            onSourcesSelected(uris, List(uris.size) { null })
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { captured: Boolean ->
        val capturedUri = pendingCameraUriString
        pendingCameraUriString = null
        if (captured && capturedUri != null) {
            onDismiss()
            onSourcesSelected(listOf(Uri.parse(capturedUri)), listOf("image/jpeg"))
        } else if (capturedUri != null) {
            coroutineScope.launch(Dispatchers.IO) {
                AndroidMediaPreprocessor.deleteTempCaptureFile(context, capturedUri)
            }
        }
    }

    val documentScannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val pageUris = scanResult?.pages?.map { it.imageUri }.orEmpty()
            if (pageUris.isNotEmpty()) {
                onDismiss()
                onSourcesSelected(pageUris, List(pageUris.size) { "image/jpeg" })
            }
        }
    }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            onDismiss()
            onSourcesSelected(listOf(uri), listOf("application/pdf"))
        }
    }

    fun launchCameraFallback() {
        val staleUri = pendingCameraUriString
        val capturesDir = File(context.cacheDir, AndroidMediaPreprocessor.CAPTURES_DIR_NAME).apply { mkdirs() }
        val targetFile = File(capturesDir, "timetable_${UUID.randomUUID()}.jpg")
        val outputUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            targetFile,
        )
        pendingCameraUriString = outputUri.toString()
        coroutineScope.launch(Dispatchers.IO) {
            if (staleUri != null) {
                AndroidMediaPreprocessor.deleteTempCaptureFile(context, staleUri)
            }
            AndroidMediaPreprocessor.cleanupStaleTempCaptures(context)
        }
        cameraLauncher.launch(outputUri)
    }

    fun launchDocumentScannerOrFallback() {
        val activity = context.findActivity()
        if (activity == null || !DocumentScannerHelper.isAvailable(context)) {
            launchCameraFallback()
            return
        }
        DocumentScannerHelper.createScannerClient(maxPages = AndroidMediaPreprocessor.MAX_FILES_PER_SCAN)
            .getStartScanIntent(activity)
            .addOnSuccessListener { intentSender ->
                runCatching {
                    documentScannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                }.onFailure {
                    launchCameraFallback()
                }
            }
            .addOnFailureListener {
                launchCameraFallback()
            }
    }

    CosmicModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Scan Timetable Chart",
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(
                text = "Upload a vector PDF (parsed completely offline), screenshots, or a photo.",
                style = MaterialTheme.typography.bodySmall,
                color = extColors.muted,
            )

            SourceOptionRow(
                icon = BunkMathIcons.DocumentPdf,
                title = "Upload PDF",
                subtitle = "Offline on-device vector parsing (up to 12 pages)",
                onClick = {
                    pdfPickerLauncher.launch(arrayOf("application/pdf"))
                },
            )

            SourceOptionRow(
                icon = BunkMathIcons.Camera,
                title = "Scan Document (Camera)",
                subtitle = "Auto crop, deskew & perspective fix",
                onClick = ::launchDocumentScannerOrFallback,
            )

            SourceOptionRow(
                icon = BunkMathIcons.Gallery,
                title = "Choose Photo(s)",
                subtitle = "Select 1–4 timetable screenshots (lossless)",
                onClick = {
                    multiPhotoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
            )

            SourceOptionRow(
                icon = BunkMathIcons.Camera,
                title = "Take Photo",
                subtitle = "Direct camera fallback",
                onClick = ::launchCameraFallback,
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun SourceOptionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val extColors = BunkMathThemeTokens.colors
    val darkMix = rememberCurrentDarkMix()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val rowShape = RoundedCornerShape(12.dp)

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(rowShape)
                .obsidianGlass(
                    shape = rowShape,
                    level = ObsidianGlassLevel.Subtle,
                    darkMix = darkMix,
                    pressed = isPressed,
                )
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .obsidianGlass(
                        shape = CircleShape,
                        level = ObsidianGlassLevel.Control,
                        darkMix = darkMix,
                        pressed = isPressed,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = extColors.muted,
                )
            }
            Icon(
                imageVector = BunkMathIcons.ChevronRight,
                contentDescription = null,
                tint = extColors.muted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
