package io.github.ksvxydv.bunkmath.ui.timetable

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSlotDraft
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import io.github.ksvxydv.bunkmath.ui.components.CosmicModalBottomSheet
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassLevel
import io.github.ksvxydv.bunkmath.ui.components.ObsidianGlassSurface
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathMetricText
import io.github.ksvxydv.bunkmath.ui.theme.BunkMathThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private const val MAX_RENDER_EDGE_PX = 1400

/**
 * Source-verification sheet rendering a slot's source PDF page with platform [PdfRenderer] on
 * [Dispatchers.Default] and drawing a crisp highlight rectangle over its exact normalized
 * [io.github.ksvxydv.bunkmath.domain.scan.Provenance] bounding box.
 */
@Composable
internal fun PdfSourceOverlaySheet(
    slot: ImportedSlotDraft,
    pdfPath: String?,
    onEditSlot: () -> Unit,
    onDismiss: () -> Unit,
) {
    val extColors = BunkMathThemeTokens.colors
    val provenance = slot.provenance
    val tokens = confidenceVisualTokens(slot.confidence)

    var renderedBitmap by remember(pdfPath, provenance?.page) { mutableStateOf<Bitmap?>(null) }
    var renderError by remember(pdfPath, provenance?.page) { mutableStateOf<String?>(null) }
    var isLoading by remember(pdfPath, provenance?.page) { mutableStateOf(true) }

    LaunchedEffect(pdfPath, provenance?.page) {
        isLoading = true
        renderError = null
        val pageNum = provenance?.page
        if (pdfPath.isNullOrBlank() || pageNum == null || pageNum < 1) {
            isLoading = false
            renderError = "No source PDF page reference available for this slot."
            return@LaunchedEffect
        }
        val result = renderPdfPageBounded(pdfPath = pdfPath, oneBasedPage = pageNum)
        result.fold(
            onSuccess = { bmp ->
                renderedBitmap = bmp
                isLoading = false
            },
            onFailure = { err ->
                renderError = err.message ?: "Could not render source PDF page."
                isLoading = false
            },
        )
    }

    DisposableEffect(renderedBitmap) {
        val current = renderedBitmap
        onDispose {
            if (current != null && !current.isRecycled) {
                current.recycle()
            }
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = slot.subjectName,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = buildString {
                            append(BunkMathFormatters.formatDayOfWeekShort(slot.dayOfWeek))
                            append(" • ")
                            append(BunkMathFormatters.formatTimeRange(slot.startTimeMinutes, slot.endTimeMinutes))
                            if (provenance != null) {
                                append(" • Page ${provenance.page} (${provenance.cellRef})")
                            }
                        },
                        style = BunkMathMetricText.Code,
                        color = extColors.muted,
                    )
                }
                ConfidenceBadge(confidence = slot.confidence)
            }

            // Rendered source PDF page with normalized bbox overlay
            val bitmap = renderedBitmap
            when {
                isLoading -> {
                    ObsidianGlassSurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 200.dp),
                        shape = RoundedCornerShape(12.dp),
                        level = ObsidianGlassLevel.Subtle,
                    ) {
                        Box(
                            modifier = Modifier.matchParentSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                bitmap != null && !bitmap.isRecycled -> {
                    val aspect = (bitmap.width.toFloat() / bitmap.height.toFloat()).coerceIn(0.4f, 2.5f)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(aspect)
                            .clip(RoundedCornerShape(10.dp))
                            .testTag("pdf_source_overlay_canvas"),
                        shape = RoundedCornerShape(10.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, extColors.border),
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = "Source PDF page ${provenance?.page ?: 1}",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize(),
                            )
                            val bbox = provenance?.bbox
                            if (bbox != null) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val left = bbox.x0.coerceIn(0f, 1f) * size.width
                                    val top = bbox.y0.coerceIn(0f, 1f) * size.height
                                    val right = bbox.x1.coerceIn(0f, 1f) * size.width
                                    val bottom = bbox.y1.coerceIn(0f, 1f) * size.height
                                    val rectW = (right - left).coerceAtLeast(2f)
                                    val rectH = (bottom - top).coerceAtLeast(2f)
                                    drawRect(
                                        color = tokens.dot.copy(alpha = 0.24f),
                                        topLeft = Offset(left, top),
                                        size = Size(rectW, rectH),
                                    )
                                    drawRect(
                                        color = tokens.dot,
                                        topLeft = Offset(left, top),
                                        size = Size(rectW, rectH),
                                        style = Stroke(width = 3.dp.toPx()),
                                    )
                                }
                            }
                        }
                    }
                }
                else -> {
                    ObsidianGlassSurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 96.dp),
                        shape = RoundedCornerShape(12.dp),
                        level = ObsidianGlassLevel.Subtle,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = renderError ?: "PDF preview unavailable.",
                                style = MaterialTheme.typography.bodySmall,
                                color = extColors.muted,
                            )
                        }
                    }
                }
            }

            if (!provenance?.rawText.isNullOrBlank()) {
                ObsidianGlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    level = ObsidianGlassLevel.Subtle,
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Source Cell Text",
                            style = MaterialTheme.typography.labelSmall,
                            color = extColors.muted,
                        )
                        Text(
                            text = provenance.rawText,
                            style = BunkMathMetricText.Code,
                        )
                    }
                }
            }

            if (slot.flags.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Checks & Flags",
                        style = MaterialTheme.typography.labelSmall,
                        color = extColors.muted,
                    )
                    slot.flags.forEach { flag ->
                        Text(
                            text = "• ${scanFlagExplanation(flag)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.content,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, extColors.border),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text("Close", style = MaterialTheme.typography.labelLarge)
                }
                Button(
                    onClick = {
                        onDismiss()
                        onEditSlot()
                    },
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text("Edit Slot", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private suspend fun renderPdfPageBounded(
    pdfPath: String,
    oneBasedPage: Int,
): Result<Bitmap> = withContext(Dispatchers.Default) {
    runCatching {
        val file = File(pdfPath)
        require(file.isFile) { "Cached PDF file is no longer present." }
        val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                val pageIndex = oneBasedPage - 1
                require(pageIndex in 0 until renderer.pageCount) {
                    "Page $oneBasedPage is out of bounds (${renderer.pageCount} pages)."
                }
                renderer.openPage(pageIndex).use { page ->
                    val maxDim = maxOf(page.width, page.height).coerceAtLeast(1)
                    val scale = (MAX_RENDER_EDGE_PX.toFloat() / maxDim.toFloat()).coerceAtMost(2.5f)
                    val bmpWidth = (page.width * scale).roundToInt().coerceAtLeast(1)
                    val bmpHeight = (page.height * scale).roundToInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(bmpWidth, bmpHeight, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(AndroidColor.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
        }
    }
}
