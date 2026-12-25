package io.github.ksvxydv.bunkmath.data.scan.image

import android.content.Context
import android.util.Log
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ksvxydv.bunkmath.domain.scan.image.CellOcrResult
import io.github.ksvxydv.bunkmath.domain.scan.image.CellOcrSource
import io.github.ksvxydv.bunkmath.domain.scan.image.GrayscaleImage
import io.github.ksvxydv.bunkmath.domain.scan.image.OcrWord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Thin Google Play Services ML Kit Text Recognition adapter implementing [CellOcrSource].
 *
 * Uses `com.google.android.gms:play-services-mlkit-text-recognition` (unbundled thin client;
 * model is managed by Google Play Services instead of bloating the APK by ~18 MB).
 */
@Singleton
class MlKitOcrSource @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : CellOcrSource {

    @Volatile
    private var client: TextRecognizer? = null
    @Volatile
    private var moduleReady: Boolean = false
    private val lock = Any()

    private fun getOrCreateClient(): TextRecognizer {
        client?.let { return it }
        return synchronized(lock) {
            client ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also {
                client = it
            }
        }
    }

    /**
     * Checks Google Play Services for the thin `vision.ocr` optional module and requests immediate
     * installation if missing. Returns `true` when the module is ready for on-device inference.
     */
    suspend fun ensureModuleReady(maxWaitMs: Long = 30_000L): Boolean = withContext(Dispatchers.Default) {
        if (moduleReady) return@withContext true
        val recognizer = getOrCreateClient()
        runCatching {
            val installer = ModuleInstall.getClient(context)
            val alreadyAvailable = installer.areModulesAvailable(recognizer).awaitResult().areModulesAvailable()
            if (alreadyAvailable) {
                moduleReady = true
                return@withContext true
            }
            val request = ModuleInstallRequest.newBuilder().addApi(recognizer).build()
            val response = installer.installModules(request).awaitResult()
            if (response.areModulesAlreadyInstalled()) {
                moduleReady = true
                return@withContext true
            }
            val deadline = System.currentTimeMillis() + maxWaitMs
            while (System.currentTimeMillis() < deadline) {
                delay(1_500L)
                val ready = installer.areModulesAvailable(recognizer).awaitResult().areModulesAvailable()
                if (ready) {
                    moduleReady = true
                    return@withContext true
                }
            }
            false
        }.onFailure { err ->
            Log.w(TAG, "ModuleInstall check/install failed: ${err.message}")
        }.getOrDefault(false)
    }

    override suspend fun recognizeCrop(
        crop: GrayscaleImage,
        upscaleFactor: Int,
        paddingPx: Int,
    ): CellOcrResult = withContext(Dispatchers.Default) {
        val scale = upscaleFactor.coerceIn(1, 4)
        val pad = paddingPx.coerceAtLeast(0)
        val bitmap = AndroidBitmapGrayscale.toPaddedUpscaledBitmap(
            image = crop,
            upscaleFactor = scale,
            paddingPx = pad,
        )
        try {
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            val recognized: Text = getOrCreateClient().process(inputImage).awaitResult()
            val words = mutableListOf<OcrWord>()
            val confidences = mutableListOf<Float>()

            for (block in recognized.textBlocks) {
                for (line in block.lines) {
                    val elements = line.elements
                    if (elements.isEmpty()) {
                        val box = line.boundingBox ?: continue
                        val text = line.text.trim()
                        if (text.isEmpty()) continue
                        words.add(
                            OcrWord(
                                text = text,
                                x0 = ((box.left - pad).toDouble() / scale).coerceIn(0.0, crop.width.toDouble()),
                                y0 = ((box.top - pad).toDouble() / scale).coerceIn(0.0, crop.height.toDouble()),
                                x1 = ((box.right - pad).toDouble() / scale).coerceIn(0.0, crop.width.toDouble()),
                                y1 = ((box.bottom - pad).toDouble() / scale).coerceIn(0.0, crop.height.toDouble()),
                            ),
                        )
                        continue
                    }
                    for (el in elements) {
                        val box = el.boundingBox ?: continue
                        val text = el.text.trim()
                        if (text.isEmpty()) continue
                        val wx0 = ((box.left - pad).toDouble() / scale).coerceIn(0.0, crop.width.toDouble())
                        val wy0 = ((box.top - pad).toDouble() / scale).coerceIn(0.0, crop.height.toDouble())
                        val wx1 = ((box.right - pad).toDouble() / scale).coerceIn(wx0, crop.width.toDouble())
                        val wy1 = ((box.bottom - pad).toDouble() / scale).coerceIn(wy0, crop.height.toDouble())
                        words.add(OcrWord(text = text, x0 = wx0, y0 = wy0, x1 = wx1, y1 = wy1))
                        val conf = el.confidence
                        if (conf > 0f) {
                            confidences.add(conf)
                        }
                    }
                }
            }

            val avgConf = if (confidences.isNotEmpty()) confidences.average().toFloat() else null
            CellOcrResult(
                words = words,
                rawText = recognized.text.trim(),
                confidence = avgConf,
                failed = false,
            )
        } catch (t: Throwable) {
            android.util.Log.e("MlKitOcrSource", "ML Kit OCR failed", t)
            CellOcrResult(
                words = emptyList(),
                rawText = "",
                confidence = null,
                failed = true,
                errorMessage = t.message ?: "ML Kit OCR failed.",
            )
        } finally {
            bitmap.recycle()
        }
    }

    override fun close() {
        synchronized(lock) {
            runCatching { client?.close() }
            client = null
        }
    }

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { exc ->
            if (cont.isActive) cont.resumeWithException(exc)
        }
        addOnCanceledListener {
            if (cont.isActive) cont.cancel()
        }
    }

    private companion object {
        const val TAG = "MlKitOcrSource"
    }
}
