package io.github.ksvxydv.bunkmath.data.scan.remote

import io.github.ksvxydv.bunkmath.BuildConfig
import io.github.ksvxydv.bunkmath.domain.scan.AiTimetableOutcome
import io.github.ksvxydv.bunkmath.domain.scan.CellRepairInput
import io.github.ksvxydv.bunkmath.domain.scan.CropTranscribeInput
import io.github.ksvxydv.bunkmath.domain.scan.FullImageParseInput
import io.github.ksvxydv.bunkmath.domain.scan.QuotaScope
import io.github.ksvxydv.bunkmath.domain.scan.RepairMeta
import io.github.ksvxydv.bunkmath.domain.scan.RepairOutcome
import io.github.ksvxydv.bunkmath.domain.scan.RepairVocabulary
import io.github.ksvxydv.bunkmath.domain.scan.ScannerError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.Base64
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.math.ceil

/**
 * Worker v2 client contract replacing legacy v1 `TimetableScannerClient`.
 *
 * Non-negotiable guardrails:
 * - NO `detect` mode.
 * - PDFs are NEVER accepted or uploaded.
 * - API keys are passed strictly via `x-goog-api-key` header (NEVER in URL query strings).
 * - BYOK requests go directly to Google's Gemini HTTPS endpoint so personal keys never touch our Worker.
 * - Degraded responses always surface `meta.degraded = true`.
 */
interface ScannerClient {
    suspend fun repairCells(
        cells: List<CellRepairInput>,
        vocabulary: RepairVocabulary = RepairVocabulary(),
    ): RepairOutcome

    suspend fun transcribeCrops(
        crops: List<CropTranscribeInput>,
        vocabulary: RepairVocabulary = RepairVocabulary(),
    ): RepairOutcome

    /**
     * Opt-in Tier-2 full-image AI Vision parse (`parse-timetable-image`).
     * Accepts 1–2 lossless PNG/WebP images ONLY — PDFs are strictly rejected.
     */
    suspend fun parseTimetableImage(
        images: List<FullImageParseInput>,
        hint: String? = null,
    ): AiTimetableOutcome = AiTimetableOutcome.Failure(
        ScannerError.InvalidRequest("Full-image AI Vision is not supported by this client."),
    )
}

/**
 * Production [ScannerClient] speaking strictly the Worker v2 envelope (`schemaVersion = 2`)
 * and routing directly to Gemini over HTTPS when the user configures an encrypted BYOK key.
 */
@Singleton
class OkHttpScannerClient private constructor(
    private val okHttpClient: OkHttpClient,
    private val byokKeyStore: ByokKeyStore,
    private val installIdProvider: () -> String,
    private val workerBaseUrl: String,
    private val geminiBaseUrl: String,
    private val primaryModel: String,
    private val fallbackModel: String,
    private val appToken: String,
) : ScannerClient {

    @Inject
    constructor(
        okHttpClient: OkHttpClient,
        byokKeyStore: ByokKeyStore,
        installIdProvider: InstallIdProvider,
    ) : this(
        okHttpClient = okHttpClient,
        byokKeyStore = byokKeyStore,
        installIdProvider = installIdProvider::getOrCreate,
        workerBaseUrl = BuildConfig.TIMETABLE_SCANNER_URL,
        geminiBaseUrl = DEFAULT_GEMINI_BASE_URL,
        primaryModel = DEFAULT_PRIMARY_MODEL,
        fallbackModel = DEFAULT_FALLBACK_MODEL,
        appToken = BuildConfig.APP_CLIENT_TOKEN,
    )

    /** Constructor allowing deterministic unit tests with custom URLs and fake OkHttp interceptors. */
    constructor(
        okHttpClient: OkHttpClient,
        byokKeyStore: ByokKeyStore = InMemoryByokKeyStore(),
        installId: String = "inst_test_0001",
        workerBaseUrl: String = BuildConfig.TIMETABLE_SCANNER_URL,
        geminiBaseUrl: String = DEFAULT_GEMINI_BASE_URL,
        primaryModel: String = DEFAULT_PRIMARY_MODEL,
        fallbackModel: String = DEFAULT_FALLBACK_MODEL,
        appToken: String = "",
    ) : this(
        okHttpClient = okHttpClient,
        byokKeyStore = byokKeyStore,
        installIdProvider = { installId },
        workerBaseUrl = workerBaseUrl,
        geminiBaseUrl = geminiBaseUrl,
        primaryModel = primaryModel,
        fallbackModel = fallbackModel,
        appToken = appToken,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    override suspend fun repairCells(
        cells: List<CellRepairInput>,
        vocabulary: RepairVocabulary,
    ): RepairOutcome {
        if (cells.isEmpty()) {
            return RepairOutcome.Failure(ScannerError.InvalidRequest("No flagged cells to repair."))
        }
        val trimmedCells = cells.take(WorkerV2RequestDto.MAX_CELLS).map {
            WorkerV2CellDto(
                cellRef = it.cellRef.trim(),
                rawText = it.rawText.trim().take(600),
                dayOfWeek = it.dayOfWeek?.takeIf { d -> d in 1..7 },
                startTime = it.startTime?.takeIf { s -> s.isNotBlank() },
                endTime = it.endTime?.takeIf { s -> s.isNotBlank() },
                reason = it.reason?.takeIf { s -> s.isNotBlank() }?.take(200),
            )
        }
        val dto = WorkerV2RequestDto(
            schemaVersion = WorkerV2RequestDto.SCHEMA_VERSION,
            mode = WorkerV2RequestDto.MODE_REPAIR_CELLS,
            cells = trimmedCells,
            vocabulary = vocabulary.toDto(),
        )
        return dispatchRequest(dto)
    }

    override suspend fun transcribeCrops(
        crops: List<CropTranscribeInput>,
        vocabulary: RepairVocabulary,
    ): RepairOutcome {
        if (crops.isEmpty()) {
            return RepairOutcome.Failure(ScannerError.InvalidRequest("No image crops to transcribe."))
        }
        val trimmedCrops = ArrayList<WorkerV2CropDto>(minOf(crops.size, WorkerV2RequestDto.MAX_CROPS))
        for (crop in crops) {
            val mime = crop.mimeType.trim().lowercase()
            if (mime.contains("pdf")) {
                return RepairOutcome.Failure(
                    ScannerError.InvalidRequest(
                        "PDF payloads are never sent to the cloud. Only PNG/WebP cell crops are supported.",
                    ),
                )
            }
            if (mime !in ALLOWED_CROP_MIMES) {
                return RepairOutcome.Failure(
                    ScannerError.InvalidRequest(
                        "Unsupported crop format '$mime'. Only lossless PNG or WebP crops are accepted.",
                    ),
                )
            }
            val canonicalBase64 = validateAndCanonicalizeCropBase64(mime, crop.base64Data)
                ?: return RepairOutcome.Failure(
                    ScannerError.InvalidRequest(
                        "PDF payloads and invalid/mismatched image crops are never sent to the cloud. Only valid PNG/WebP cell crops are supported.",
                    ),
                )
            if (trimmedCrops.size < WorkerV2RequestDto.MAX_CROPS) {
                trimmedCrops.add(
                    WorkerV2CropDto(
                        cellRef = crop.cellRef.trim(),
                        mimeType = mime,
                        base64Data = canonicalBase64,
                        dayOfWeek = crop.dayOfWeek?.takeIf { d -> d in 1..7 },
                        startTime = crop.startTime?.takeIf { s -> s.isNotBlank() },
                        endTime = crop.endTime?.takeIf { s -> s.isNotBlank() },
                        ocrHint = crop.ocrHint?.takeIf { s -> s.isNotBlank() }?.take(400),
                    ),
                )
            }
        }
        val dto = WorkerV2RequestDto(
            schemaVersion = WorkerV2RequestDto.SCHEMA_VERSION,
            mode = WorkerV2RequestDto.MODE_TRANSCRIBE_CROPS,
            crops = trimmedCrops,
            vocabulary = vocabulary.toDto(),
        )
        return dispatchRequest(dto)
    }

    override suspend fun parseTimetableImage(
        images: List<FullImageParseInput>,
        hint: String?,
    ): AiTimetableOutcome {
        if (images.isEmpty() || images.size > WorkerV2RequestDto.MAX_FULL_IMAGES) {
            return AiTimetableOutcome.Failure(
                ScannerError.InvalidRequest("Select 1 or 2 timetable PNG/WebP images for AI Vision."),
            )
        }
        val validatedImages = ArrayList<WorkerV2FullImageDto>(images.size)
        for (img in images) {
            val mime = img.mimeType.trim().lowercase()
            if (mime.contains("pdf") || mime !in ALLOWED_CROP_MIMES) {
                return AiTimetableOutcome.Failure(
                    ScannerError.InvalidRequest(
                        "PDF payloads are never uploaded. Only lossless PNG or WebP images are supported.",
                    ),
                )
            }
            val canonicalBase64 = validateAndCanonicalizeCropBase64(mime, img.base64Data)
                ?: return AiTimetableOutcome.Failure(
                    ScannerError.InvalidRequest(
                        "Invalid or mismatched image payload. Only valid PNG or WebP images are accepted.",
                    ),
                )
            validatedImages.add(
                WorkerV2FullImageDto(
                    mimeType = mime,
                    base64Data = canonicalBase64,
                    pageHint = img.pageHint?.trim()?.takeIf { it.isNotEmpty() }?.take(120),
                ),
            )
        }
        val dto = WorkerV2RequestDto(
            schemaVersion = WorkerV2RequestDto.SCHEMA_VERSION,
            mode = WorkerV2RequestDto.MODE_PARSE_TIMETABLE_IMAGE,
            images = validatedImages,
            hint = hint?.trim()?.takeIf { it.isNotEmpty() }?.take(240),
        )
        val byokKey = byokKeyStore.getKey()
        return if (!byokKey.isNullOrBlank()) {
            executeFullImageDirectByok(dto = dto, apiKey = byokKey)
        } else {
            executeFullImageViaWorkerV2(dto = dto)
        }
    }

    private suspend fun executeFullImageViaWorkerV2(dto: WorkerV2RequestDto): AiTimetableOutcome =
        withContext(Dispatchers.IO) {
            val encoded = try {
                json.encodeToString(dto)
            } catch (_: SerializationException) {
                return@withContext AiTimetableOutcome.Failure(
                    ScannerError.InvalidRequest("Could not encode AI Vision request."),
                )
            }
            val request = Request.Builder()
                .url(workerBaseUrl)
                .header(HEADER_CLIENT, HEADER_CLIENT_VALUE)
                .header(HEADER_INSTALL_ID, installIdProvider())
                .apply {
                    if (appToken.isNotBlank()) {
                        header(HEADER_APP_TOKEN, appToken)
                    }
                }
                .post(encoded.toRequestBody(MEDIA_TYPE_JSON))
                .build()

            when (val http = executeHttp(request)) {
                is HttpResult.IoFailure -> AiTimetableOutcome.Failure(http.error)
                is HttpResult.Success -> parseFullImageWorkerV2Response(
                    statusCode = http.code,
                    rawBody = http.body,
                    retryAfterHeader = http.retryAfterHeader,
                )
            }
        }

    private suspend fun executeFullImageDirectByok(
        dto: WorkerV2RequestDto,
        apiKey: String,
    ): AiTimetableOutcome = withContext(Dispatchers.IO) {
        val primary = callGeminiFullImageDirect(dto, apiKey, primaryModel, degraded = false)
        if (primary is AiTimetableOutcome.Success) return@withContext primary
        val shouldFallback = primary is AiTimetableOutcome.Failure && (
            primary.error is ScannerError.ServiceBusy ||
                primary.error is ScannerError.QuotaExceeded
            )
        if (shouldFallback && fallbackModel.isNotBlank() && fallbackModel != primaryModel) {
            return@withContext callGeminiFullImageDirect(dto, apiKey, fallbackModel, degraded = true)
        }
        primary
    }

    private suspend fun callGeminiFullImageDirect(
        dto: WorkerV2RequestDto,
        apiKey: String,
        model: String,
        degraded: Boolean,
    ): AiTimetableOutcome {
        val startedAt = System.currentTimeMillis()
        val requestId = "byok_${UUID.randomUUID()}"
        val endpoint = "${geminiBaseUrl.trimEnd('/')}/models/$model:generateContent"
        val bodyJson = buildGeminiFullImageRequestBody(dto)
        val request = Request.Builder()
            .url(endpoint)
            .header(HEADER_GEMINI_API_KEY, apiKey)
            .post(bodyJson.toRequestBody(MEDIA_TYPE_JSON))
            .build()
        val http = executeHttp(request)
        val latencyMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
        if (http is HttpResult.IoFailure) return AiTimetableOutcome.Failure(http.error)
        http as HttpResult.Success
        val meta = RepairMeta(
            requestId = requestId,
            provider = "gemini-byok",
            model = model,
            degraded = degraded,
            latencyMs = latencyMs,
            cached = false,
            schemaVersion = WorkerV2RequestDto.SCHEMA_VERSION,
        )
        if (http.code == 401 || http.code == 403) {
            return AiTimetableOutcome.Failure(
                ScannerError.InvalidByokKey("Gemini rejected the configured API key."),
                meta = meta,
            )
        }
        if (http.code == 429) {
            val (scope, retryAfter) = parseGoogleQuota(http.body, http.retryAfterHeader)
            return AiTimetableOutcome.Failure(
                ScannerError.QuotaExceeded(scope = scope, retryAfterSec = retryAfter),
                meta = meta,
            )
        }
        if (http.code == 503 || http.code == 502 || http.code == 504) {
            return AiTimetableOutcome.Failure(
                ScannerError.ServiceBusy(retryAfterSec = parseRetryAfter(http.retryAfterHeader) ?: 15),
                meta = meta,
            )
        }
        if (http.code !in 200..299) {
            return AiTimetableOutcome.Failure(
                ScannerError.UpstreamFailure("Gemini returned an error (${http.code})."),
                meta = meta,
            )
        }
        return try {
            val root = json.parseToJsonElement(http.body).jsonObject
            val candidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: return AiTimetableOutcome.Failure(
                    ScannerError.UpstreamFailure("Gemini returned no candidates."),
                    meta = meta,
                )
            val finishReason = candidate["finishReason"]?.jsonPrimitive?.contentOrNull
            if (finishReason != "STOP") {
                return AiTimetableOutcome.Failure(
                    ScannerError.UpstreamFailure("Gemini output did not finish cleanly ($finishReason)."),
                    meta = meta,
                )
            }
            val text = candidate["content"]?.jsonObject
                ?.get("parts")?.jsonArray
                ?.firstNotNullOfOrNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                ?.trim()
                ?.removePrefix("```json")
                ?.removePrefix("```")
                ?.removeSuffix("```")
                ?.trim()
                ?: return AiTimetableOutcome.Failure(
                    ScannerError.UpstreamFailure("Gemini returned empty content."),
                    meta = meta,
                )
            val parsed = json.decodeFromString<WorkerV2ParsedTimetableDto>(text)
            AiTimetableOutcome.Success(payload = parsed.toDomain(), meta = meta)
        } catch (_: Exception) {
            AiTimetableOutcome.Failure(
                ScannerError.UpstreamFailure("Gemini returned invalid or truncated JSON."),
                meta = meta,
            )
        }
    }

    private fun parseFullImageWorkerV2Response(
        statusCode: Int,
        rawBody: String,
        retryAfterHeader: String? = null,
    ): AiTimetableOutcome {
        val headerRetryAfter = parseRetryAfter(retryAfterHeader)
        if (statusCode == 401 || statusCode == 403) {
            val env = decodeWorkerV2FullEnvelopeOrNull(rawBody)
            return AiTimetableOutcome.Failure(
                error = ScannerError.Unauthorized(detail = env?.error?.message),
                meta = env?.meta?.toDomain(),
            )
        }
        if (statusCode == 429) {
            val env = decodeWorkerV2FullEnvelopeOrNull(rawBody)
            val err = env?.error
            val mapped = when (err?.kind?.trim()?.lowercase()) {
                "quota" -> ScannerError.QuotaExceeded(
                    scope = err.quota.toScope(),
                    retryAfterSec = err.retryAfterSec ?: headerRetryAfter,
                    detail = err.message,
                )
                else -> ScannerError.RateLimited(
                    retryAfterSec = err?.retryAfterSec ?: headerRetryAfter,
                    detail = err?.message,
                )
            }
            return AiTimetableOutcome.Failure(error = mapped, meta = env?.meta?.toDomain())
        }
        if (statusCode in 500..599) {
            val env = decodeWorkerV2FullEnvelopeOrNull(rawBody)
            val err = env?.error
            val mapped = if (err?.kind?.trim()?.lowercase() == "busy") {
                ScannerError.ServiceBusy(err.retryAfterSec ?: headerRetryAfter, err.message)
            } else {
                ScannerError.UpstreamFailure(err?.message ?: "AI Vision server error ($statusCode).")
            }
            return AiTimetableOutcome.Failure(error = mapped, meta = env?.meta?.toDomain())
        }
        if (statusCode !in 200..299) {
            val env = decodeWorkerV2FullEnvelopeOrNull(rawBody)
            val err = env?.error
            val mapped = if (statusCode == 413) {
                ScannerError.InvalidRequest(err?.message ?: "Timetable image is too large to upload.")
            } else {
                ScannerError.InvalidRequest(err?.message ?: "AI Vision request failed ($statusCode).")
            }
            return AiTimetableOutcome.Failure(error = mapped, meta = env?.meta?.toDomain())
        }
        val envelope = decodeWorkerV2FullEnvelopeOrNull(rawBody)
            ?: return AiTimetableOutcome.Failure(ScannerError.UpstreamFailure("Could not decode AI Vision response."))
        val meta = envelope.meta?.toDomain()
            ?: return AiTimetableOutcome.Failure(ScannerError.UpstreamFailure("AI Vision response missing meta envelope."))
        if (envelope.ok && envelope.data != null) {
            return AiTimetableOutcome.Success(payload = envelope.data.toDomain(), meta = meta)
        }
        return AiTimetableOutcome.Failure(
            ScannerError.UpstreamFailure(envelope.error?.message ?: "AI Vision returned no timetable data."),
            meta = meta,
        )
    }

    private fun decodeWorkerV2FullEnvelopeOrNull(rawBody: String): WorkerV2FullImageResponseDto? {
        if (rawBody.isBlank()) return null
        return try {
            json.decodeFromString<WorkerV2FullImageResponseDto>(rawBody)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun buildGeminiFullImageRequestBody(dto: WorkerV2RequestDto): String {
        val hintLine = dto.hint?.let { "User hint: $it\n" }.orEmpty()
        val prompt = buildString {
            append("You are extracting a complete structured weekly class timetable from the attached image(s) for BunkMath. ")
            append("Support any layout: ruled grids, borderless pastel card tables, transposed days-as-columns tables, 12h AM/PM or 24h times, non-hourly intervals, 1h or 2h lunch breaks, code-less subject names, and bottom faculty directories or two-column legends. ")
            append("dayOfWeek: 1=Monday..7=Sunday. startMinutes/endMinutes: minutes since midnight (0<=start<end<=1440). ")
            append("Skip lunch and non-academic activities (like EAA-B). Keep LECTURE/LAB/TUTORIAL distinct. Strip 'Room:'/'Prof.' prefixes (keep commas inside room names). Expand faculty initials. Never merge adjacent hours if room/instructor/batch/type differs. ")
            append(hintLine)
            append("Return ONLY strict JSON matching: ")
            append("""{"title":"","columns":[{"startMinutes":480,"endMinutes":540,"isLunch":false}],"subjects":[{"code":"","name":"","shortName":""}],"faculty":[{"key":"","fullName":""}],"slots":[{"dayOfWeek":1,"startMinutes":480,"endMinutes":540,"subjectName":"","subjectCode":"","componentType":"LECTURE|LAB|TUTORIAL|OTHER","room":"","instructor":"","batch":"","rawText":"","confidenceHint":"HIGH|MEDIUM|LOW"}]}""")
        }
        val parts = buildJsonArray {
            add(buildJsonObject { put("text", prompt) })
            dto.images.orEmpty().forEach { img ->
                add(
                    buildJsonObject {
                        put(
                            "inlineData",
                            buildJsonObject {
                                put("mimeType", img.mimeType)
                                put("data", img.base64Data)
                            },
                        )
                    },
                )
            }
        }
        return buildJsonObject {
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put("parts", parts)
                        },
                    )
                },
            )
            put(
                "generationConfig",
                buildJsonObject {
                    put("responseMimeType", "application/json")
                    put("temperature", 0)
                    put("maxOutputTokens", 4096)
                },
            )
        }.toString()
    }

    private suspend fun dispatchRequest(dto: WorkerV2RequestDto): RepairOutcome {
        val byokKey = byokKeyStore.getKey()
        return if (!byokKey.isNullOrBlank()) {
            executeDirectByok(dto = dto, apiKey = byokKey)
        } else {
            executeViaWorkerV2(dto = dto)
        }
    }

    private suspend fun executeViaWorkerV2(dto: WorkerV2RequestDto): RepairOutcome =
        withContext(Dispatchers.IO) {
            val encoded = try {
                json.encodeToString(dto)
            } catch (_: SerializationException) {
                return@withContext RepairOutcome.Failure(
                    ScannerError.InvalidRequest("Could not encode repair request."),
                )
            }

            val request = Request.Builder()
                .url(workerBaseUrl)
                .header(HEADER_CLIENT, HEADER_CLIENT_VALUE)
                .header(HEADER_INSTALL_ID, installIdProvider())
                .apply {
                    if (appToken.isNotBlank()) {
                        header(HEADER_APP_TOKEN, appToken)
                    }
                }
                .post(encoded.toRequestBody(MEDIA_TYPE_JSON))
                .build()

            when (val http = executeHttp(request)) {
                is HttpResult.IoFailure -> RepairOutcome.Failure(http.error)
                is HttpResult.Success -> parseWorkerV2Response(
                    statusCode = http.code,
                    rawBody = http.body,
                    retryAfterHeader = http.retryAfterHeader,
                )
            }
        }

    /**
     * Direct HTTPS call to Google Gemini using the user's personal BYOK key in `x-goog-api-key`
     * header (zero key exposure to our Cloudflare Worker, zero keys in URL query strings).
     */
    private suspend fun executeDirectByok(
        dto: WorkerV2RequestDto,
        apiKey: String,
    ): RepairOutcome = withContext(Dispatchers.IO) {
        val primaryOutcome = callGeminiDirect(
            dto = dto,
            apiKey = apiKey,
            model = primaryModel,
            degraded = false,
        )
        if (primaryOutcome is RepairOutcome.Success) return@withContext primaryOutcome

        val shouldFallback = primaryOutcome is RepairOutcome.Failure && (
            primaryOutcome.error is ScannerError.ServiceBusy ||
                primaryOutcome.error is ScannerError.QuotaExceeded
            )
        if (shouldFallback && fallbackModel.isNotBlank() && fallbackModel != primaryModel) {
            val secondary = callGeminiDirect(
                dto = dto,
                apiKey = apiKey,
                model = fallbackModel,
                degraded = true,
            )
            return@withContext secondary
        }
        primaryOutcome
    }

    private suspend fun callGeminiDirect(
        dto: WorkerV2RequestDto,
        apiKey: String,
        model: String,
        degraded: Boolean,
    ): RepairOutcome {
        val startedAt = System.currentTimeMillis()
        val requestId = "byok_${UUID.randomUUID()}"
        val endpoint = "${geminiBaseUrl.trimEnd('/')}/models/$model:generateContent"
        val bodyJson = buildGeminiRequestBody(dto)

        val request = Request.Builder()
            .url(endpoint)
            .header(HEADER_GEMINI_API_KEY, apiKey)
            .post(bodyJson.toRequestBody(MEDIA_TYPE_JSON))
            .build()

        val http = executeHttp(request)
        val latencyMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
        if (http is HttpResult.IoFailure) {
            return RepairOutcome.Failure(http.error)
        }
        http as HttpResult.Success
        val meta = RepairMeta(
            requestId = requestId,
            provider = "gemini-byok",
            model = model,
            degraded = degraded,
            latencyMs = latencyMs,
            cached = false,
            schemaVersion = WorkerV2RequestDto.SCHEMA_VERSION,
        )

        if (http.code == 401 || http.code == 403) {
            return RepairOutcome.Failure(
                ScannerError.InvalidByokKey("Gemini rejected the configured API key."),
                meta = meta,
            )
        }
        if (http.code == 429) {
            val (scope, retryAfter) = parseGoogleQuota(http.body, http.retryAfterHeader)
            return RepairOutcome.Failure(
                ScannerError.QuotaExceeded(scope = scope, retryAfterSec = retryAfter),
                meta = meta,
            )
        }
        if (http.code == 503 || http.code == 502 || http.code == 504) {
            return RepairOutcome.Failure(
                ScannerError.ServiceBusy(retryAfterSec = parseRetryAfter(http.retryAfterHeader) ?: 15),
                meta = meta,
            )
        }
        if (http.code !in 200..299) {
            return RepairOutcome.Failure(
                ScannerError.UpstreamFailure("Gemini returned an error (${http.code})."),
                meta = meta,
            )
        }

        return parseGeminiSuccessBody(http.body, meta)
    }

    internal fun parseWorkerV2Response(
        statusCode: Int,
        rawBody: String,
        retryAfterHeader: String? = null,
    ): RepairOutcome {
        val headerRetryAfter = parseRetryAfter(retryAfterHeader)

        if (statusCode == 401 || statusCode == 403) {
            val env = decodeWorkerV2EnvelopeOrNull(rawBody)
            return RepairOutcome.Failure(
                error = ScannerError.Unauthorized(detail = env?.error?.message),
                meta = env?.meta?.toDomain(),
            )
        }

        if (statusCode == 429) {
            val env = decodeWorkerV2EnvelopeOrNull(rawBody)
            val err = env?.error
            val mapped = when (err?.kind?.trim()?.lowercase()) {
                "quota" -> ScannerError.QuotaExceeded(
                    scope = err.quota.toScope(),
                    retryAfterSec = err.retryAfterSec ?: headerRetryAfter,
                    detail = err.message,
                )
                "rate_limited" -> ScannerError.RateLimited(
                    retryAfterSec = err.retryAfterSec ?: headerRetryAfter,
                    detail = err.message,
                )
                else -> ScannerError.RateLimited(
                    retryAfterSec = err?.retryAfterSec ?: headerRetryAfter,
                    detail = err?.message,
                )
            }
            return RepairOutcome.Failure(error = mapped, meta = env?.meta?.toDomain())
        }

        if (statusCode in 500..599) {
            val env = decodeWorkerV2EnvelopeOrNull(rawBody)
            val err = env?.error
            val mapped = if (err?.kind?.trim()?.lowercase() == "busy") {
                ScannerError.ServiceBusy(
                    retryAfterSec = err.retryAfterSec ?: headerRetryAfter,
                    detail = err.message,
                )
            } else {
                ScannerError.UpstreamFailure(
                    detail = err?.message ?: "Cloud repair server error ($statusCode).",
                )
            }
            return RepairOutcome.Failure(error = mapped, meta = env?.meta?.toDomain())
        }

        if (statusCode !in 200..299) {
            val env = decodeWorkerV2EnvelopeOrNull(rawBody)
            val err = env?.error
            val mapped = when (err?.kind?.trim()?.lowercase()) {
                "unauthorized" -> ScannerError.Unauthorized(detail = err.message)
                "invalid" -> ScannerError.InvalidRequest(detail = err.message)
                "quota" -> ScannerError.QuotaExceeded(
                    scope = err.quota.toScope(),
                    retryAfterSec = err.retryAfterSec ?: headerRetryAfter,
                    detail = err.message,
                )
                "busy" -> ScannerError.ServiceBusy(
                    retryAfterSec = err.retryAfterSec ?: headerRetryAfter,
                    detail = err.message,
                )
                "rate_limited" -> ScannerError.RateLimited(
                    retryAfterSec = err.retryAfterSec ?: headerRetryAfter,
                    detail = err.message,
                )
                else -> if (statusCode == 413) {
                    ScannerError.InvalidRequest(detail = err?.message ?: "Repair request was too large.")
                } else {
                    ScannerError.UpstreamFailure(detail = err?.message ?: "Cloud repair returned an error ($statusCode).")
                }
            }
            return RepairOutcome.Failure(error = mapped, meta = env?.meta?.toDomain())
        }

        if (rawBody.isBlank()) {
            return RepairOutcome.Failure(ScannerError.UpstreamFailure("Cloud repair returned an empty response."))
        }
        val envelope = decodeWorkerV2EnvelopeOrNull(rawBody)
            ?: return RepairOutcome.Failure(ScannerError.UpstreamFailure("Could not decode Worker v2 response."))

        val rawMeta = envelope.meta
            ?: return RepairOutcome.Failure(
                ScannerError.UpstreamFailure("Worker v2 response missing meta envelope."),
            )
        val meta = rawMeta.toDomain()
        if (rawMeta.schemaVersion != WorkerV2RequestDto.SCHEMA_VERSION) {
            return RepairOutcome.Failure(
                ScannerError.UpstreamFailure(
                    "Unsupported Worker v2 schemaVersion (${rawMeta.schemaVersion ?: "missing"}).",
                ),
                meta = meta,
            )
        }

        if (envelope.ok) {
            val data = envelope.data
                ?: return RepairOutcome.Failure(
                    ScannerError.UpstreamFailure("Worker v2 response missing data payload."),
                    meta = meta,
                )
            val results = data.results.mapNotNull { it.toDomain() }
            return RepairOutcome.Success(results = results, meta = meta)
        }

        val err = envelope.error
            ?: return RepairOutcome.Failure(
                ScannerError.UpstreamFailure("Worker v2 error response missing error details."),
                meta = meta,
            )

        val mappedError = when (err.kind.trim().lowercase()) {
            "unauthorized" -> ScannerError.Unauthorized(detail = err.message)
            "quota" -> ScannerError.QuotaExceeded(
                scope = err.quota.toScope(),
                retryAfterSec = err.retryAfterSec ?: headerRetryAfter,
                detail = err.message,
            )
            "busy" -> ScannerError.ServiceBusy(
                retryAfterSec = err.retryAfterSec ?: headerRetryAfter,
                detail = err.message,
            )
            "rate_limited" -> ScannerError.RateLimited(
                retryAfterSec = err.retryAfterSec ?: headerRetryAfter,
                detail = err.message,
            )
            "invalid" -> ScannerError.InvalidRequest(detail = err.message)
            else -> ScannerError.UpstreamFailure(detail = err.message)
        }
        return RepairOutcome.Failure(error = mappedError, meta = meta)
    }

    private fun decodeWorkerV2EnvelopeOrNull(rawBody: String): WorkerV2ResponseDto? {
        if (rawBody.isBlank()) return null
        return try {
            json.decodeFromString<WorkerV2ResponseDto>(rawBody)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun parseGeminiSuccessBody(rawBody: String, meta: RepairMeta): RepairOutcome {
        return try {
            val root = json.parseToJsonElement(rawBody).jsonObject
            val candidate = root["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: return RepairOutcome.Failure(
                    ScannerError.UpstreamFailure("Gemini returned no candidates."),
                    meta = meta,
                )
            val finishReason = candidate["finishReason"]?.jsonPrimitive?.contentOrNull
            if (finishReason != "STOP") {
                return RepairOutcome.Failure(
                    ScannerError.UpstreamFailure("Gemini output did not finish cleanly ($finishReason)."),
                    meta = meta,
                )
            }
            val text = candidate["content"]?.jsonObject
                ?.get("parts")?.jsonArray
                ?.firstNotNullOfOrNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
                ?.trim()
                ?.removePrefix("```json")
                ?.removePrefix("```")
                ?.removeSuffix("```")
                ?.trim()
                ?: return RepairOutcome.Failure(
                    ScannerError.UpstreamFailure("Gemini returned empty content."),
                    meta = meta,
                )
            val data = json.decodeFromString<WorkerV2DataDto>(text)
            RepairOutcome.Success(
                results = data.results.mapNotNull { it.toDomain() },
                meta = meta,
            )
        } catch (_: Exception) {
            RepairOutcome.Failure(
                ScannerError.UpstreamFailure("Gemini returned invalid or truncated JSON."),
                meta = meta,
            )
        }
    }

    private fun buildGeminiRequestBody(dto: WorkerV2RequestDto): String {
        val prompt = buildString {
            append("You are repairing flagged timetable cells for BunkMath. ")
            append("Return ONLY strict JSON matching ")
            append("""{"results":[{"cellRef":"...","rawText":"...","unparseable":false,"note":"optional","slots":[{"subjectCode":"","subjectName":"...","componentType":"LECTURE|LAB|TUTORIAL|OTHER","dayOfWeek":1,"startTime":"09:00","endTime":"10:00","room":"","section":"","batch":"","instructor":""}]}]}.""")
            append(" If ambiguous or unreadable, set unparseable:true and slots:[]. Never invent classes.\n")
            dto.vocabulary?.let { append("Vocabulary: ${json.encodeToString(it)}\n") }
            if (dto.mode == WorkerV2RequestDto.MODE_REPAIR_CELLS) {
                append("Cells: ${json.encodeToString(dto.cells.orEmpty())}")
            } else {
                append(
                    "Crops metadata (in order): " + json.encodeToString(
                        dto.crops.orEmpty().map {
                            mapOf(
                                "cellRef" to it.cellRef,
                                "dayOfWeek" to (it.dayOfWeek?.toString() ?: ""),
                                "startTime" to (it.startTime ?: ""),
                                "endTime" to (it.endTime ?: ""),
                                "ocrHint" to (it.ocrHint ?: ""),
                            )
                        },
                    ),
                )
            }
        }
        val parts = buildJsonArray {
            add(buildJsonObject { put("text", prompt) })
            if (dto.mode == WorkerV2RequestDto.MODE_TRANSCRIBE_CROPS) {
                dto.crops.orEmpty().forEach { crop ->
                    add(
                        buildJsonObject {
                            put(
                                "inlineData",
                                buildJsonObject {
                                    put("mimeType", crop.mimeType)
                                    put("data", crop.base64Data)
                                },
                            )
                        },
                    )
                }
            }
        }
        val root = buildJsonObject {
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put("parts", parts)
                        },
                    )
                },
            )
            put(
                "generationConfig",
                buildJsonObject {
                    put("responseMimeType", "application/json")
                    put("temperature", 0)
                    put("maxOutputTokens", 2048)
                },
            )
        }
        return root.toString()
    }

    private suspend fun executeHttp(request: Request): HttpResult =
        suspendCancellableCoroutine { continuation ->
            val call = okHttpClient.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isActive) return
                    val err = if (isTimeout(e)) ScannerError.Timeout() else ScannerError.Offline()
                    continuation.resume(HttpResult.IoFailure(err))
                }

                override fun onResponse(call: Call, response: Response) {
                    val outcome = response.use { res ->
                        val body = try {
                            res.body?.string().orEmpty()
                        } catch (e: IOException) {
                            val err = if (isTimeout(e)) ScannerError.Timeout() else ScannerError.Offline()
                            return@use HttpResult.IoFailure(err)
                        }
                        HttpResult.Success(
                            code = res.code,
                            body = body,
                            retryAfterHeader = res.header("Retry-After"),
                        )
                    }
                    if (continuation.isActive) continuation.resume(outcome)
                }
            })
        }

    private fun isTimeout(e: IOException): Boolean =
        e is SocketTimeoutException ||
            (e is InterruptedIOException &&
                (e.message == null ||
                    e.message!!.contains("timeout", ignoreCase = true) ||
                    e.message!!.contains("timed out", ignoreCase = true)))

    private fun parseRetryAfter(header: String?): Int? =
        header?.trim()?.toIntOrNull()?.takeIf { it > 0 }

    private fun parseGoogleQuota(rawBody: String, retryAfterHeader: String?): Pair<QuotaScope, Int?> {
        var retryAfter = parseRetryAfter(retryAfterHeader)
        var scope = QuotaScope.UNKNOWN
        runCatching {
            val errObj = json.parseToJsonElement(rawBody).jsonObject["error"]?.jsonObject
            val msg = errObj?.get("message")?.jsonPrimitive?.contentOrNull.orEmpty()
            val details = errObj?.get("details") as? JsonArray
            val haystack = StringBuilder(msg)
            details?.forEach { elem ->
                val d = elem as? JsonObject ?: return@forEach
                if (retryAfter == null) {
                    val delayStr = (d["retryDelay"] as? JsonPrimitive)?.contentOrNull
                    if (delayStr != null && delayStr.endsWith("s", ignoreCase = true)) {
                        delayStr.dropLast(1).toDoubleOrNull()?.let {
                            retryAfter = ceil(it).toInt().coerceAtLeast(1)
                        }
                    }
                }
                (d["violations"] as? JsonArray)?.forEach { vElem ->
                    val v = vElem as? JsonObject ?: return@forEach
                    (v["quotaId"] as? JsonPrimitive)?.contentOrNull?.let { haystack.append(' ').append(it) }
                    (v["quotaMetric"] as? JsonPrimitive)?.contentOrNull?.let { haystack.append(' ').append(it) }
                }
            }
            val lower = haystack.toString().lowercase()
            scope = when {
                lower.contains("perday") || lower.contains("per_day") ||
                    lower.contains("per day") || lower.contains("daily") || lower.contains("rpd") -> QuotaScope.DAY
                lower.contains("perminute") || lower.contains("per_minute") ||
                    lower.contains("per minute") || lower.contains("minute") ||
                    lower.contains("rpm") || lower.contains("tpm") -> QuotaScope.MINUTE
                else -> QuotaScope.UNKNOWN
            }
        }
        return scope to (retryAfter ?: if (scope == QuotaScope.DAY) 86_400 else 60)
    }

    private fun RepairVocabulary.toDto(): WorkerV2VocabularyDto = WorkerV2VocabularyDto(
        subjects = subjects.distinct().take(80),
        sections = sections.distinct().take(40),
        instructors = instructors.distinct().take(80),
        rooms = rooms.distinct().take(80),
    )

    private sealed interface HttpResult {
        data class Success(val code: Int, val body: String, val retryAfterHeader: String?) : HttpResult
        data class IoFailure(val error: ScannerError) : HttpResult
    }

    companion object {
        const val HEADER_CLIENT = "X-BunkMath-Client"
        const val HEADER_CLIENT_VALUE = "bunkmath-android"
        const val HEADER_INSTALL_ID = "X-BunkMath-Install-Id"
        const val HEADER_APP_TOKEN = "X-BunkMath-App-Token"
        const val HEADER_GEMINI_API_KEY = "x-goog-api-key"

        const val DEFAULT_GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        const val DEFAULT_PRIMARY_MODEL = "gemini-3.8-flash"
        const val DEFAULT_FALLBACK_MODEL = "gemini-3.5-flash-lite"

        private const val PDF_BASE64_MAGIC = "JVBERi0"
        private val ALLOWED_CROP_MIMES = setOf("image/png", "image/webp")
        private val MEDIA_TYPE_JSON = "application/json; charset=utf-8".toMediaType()
        private val ASCII_WHITESPACE_RE = Regex("[\\t\\n\\u000B\\u000C\\r ]+")
        private val LEADING_ASCII_WHITESPACE_RE = Regex("^[\\t\\n\\u000B\\u000C\\r ]+")
        private val STRICT_BASE64_RE = Regex("^[A-Za-z0-9+/]+={0,2}$")
        private val PNG_MAGIC_BYTES = byteArrayOf(
            0x89.toByte(),
            0x50,
            0x4E,
            0x47,
            0x0D,
            0x0A,
            0x1A,
            0x0A,
        )

        private fun validateAndCanonicalizeCropBase64(declaredMime: String, rawBase64: String): String? {
            val leadingTrimmed = rawBase64.replaceFirst(LEADING_ASCII_WHITESPACE_RE, "")
            if (leadingTrimmed.startsWith("data:", ignoreCase = true)) return null
            if (rawBase64.length > WorkerV2RequestDto.MAX_CROP_BASE64_LENGTH * 2) return null

            val stripped = rawBase64.replace(ASCII_WHITESPACE_RE, "")
            if (stripped.startsWith(PDF_BASE64_MAGIC)) return null
            if (
                stripped.length < 8 ||
                stripped.length > WorkerV2RequestDto.MAX_CROP_BASE64_LENGTH ||
                stripped.length % 4 != 0 ||
                !STRICT_BASE64_RE.matches(stripped)
            ) {
                return null
            }

            val bytes = try {
                Base64.getDecoder().decode(stripped)
            } catch (_: IllegalArgumentException) {
                return null
            }
            val canonical = Base64.getEncoder().encodeToString(bytes)
            if (canonical != stripped) return null

            val sniffedMime = sniffAllowedImageMime(bytes) ?: return null
            if (sniffedMime != declaredMime) return null
            return canonical
        }

        private fun sniffAllowedImageMime(bytes: ByteArray): String? {
            if (bytes.size >= PNG_MAGIC_BYTES.size) {
                var isPng = true
                for (i in PNG_MAGIC_BYTES.indices) {
                    if (bytes[i] != PNG_MAGIC_BYTES[i]) {
                        isPng = false
                        break
                    }
                }
                if (isPng) return "image/png"
            }
            if (
                bytes.size >= 12 &&
                bytes[0] == 0x52.toByte() && // R
                bytes[1] == 0x49.toByte() && // I
                bytes[2] == 0x46.toByte() && // F
                bytes[3] == 0x46.toByte() && // F
                bytes[8] == 0x57.toByte() && // W
                bytes[9] == 0x45.toByte() && // E
                bytes[10] == 0x42.toByte() && // B
                bytes[11] == 0x50.toByte() // P
            ) {
                return "image/webp"
            }
            return null
        }
    }
}
