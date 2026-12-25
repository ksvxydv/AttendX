package io.github.ksvxydv.bunkmath.data.scan.session

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.scan.ColumnKind
import io.github.ksvxydv.bunkmath.domain.scan.ColumnModel
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.DetectedSection
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSlotDraft
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSubjectDraft
import io.github.ksvxydv.bunkmath.domain.scan.NormalizedBBox
import io.github.ksvxydv.bunkmath.domain.scan.Provenance
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanWarning
import io.github.ksvxydv.bunkmath.domain.scan.SubjectMatchStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Source pipeline classification stored inside a persisted [ScanSession]. */
@Serializable
enum class ScanSessionSourceMode {
    UNKNOWN,
    PDF_VECTOR,
    IMAGE_ON_DEVICE,
    IMAGE_FALLBACK,
}

/** High-level persisted phase of a [ScanSession]. */
@Serializable
enum class PersistedSessionPhase {
    INIT,
    CONFIRM_SECTION,
    REVIEW,
    ERROR,
}

/** Serializable source URI + optional MIME type inside a [ScanSession]. */
@Serializable
data class PersistedScanSource(
    val uri: String,
    val mimeType: String? = null,
)

/** Serializable detected section + batch options for confirmation restore. */
@Serializable
data class PersistedDetectedSection(
    val label: String,
    val code: String = "",
    val batches: List<String> = emptyList(),
)

/** Serializable bounding box in normalized `[0f, 1f]` page coordinates. */
@Serializable
data class PersistedBBox(
    val x0: Float,
    val y0: Float,
    val x1: Float,
    val y1: Float,
)

/** Serializable cell provenance for source-overlay highlighting across process death. */
@Serializable
data class PersistedProvenance(
    val page: Int,
    val cellRef: String,
    val bbox: PersistedBBox? = null,
    val rawText: String = "",
)

/** Serializable warning attached to headers, charts, or review state. */
@Serializable
data class PersistedScanWarning(
    val flag: String? = null,
    val message: String,
    val severity: String = Confidence.AMBER.name,
    val cellRef: String? = null,
)

/** Serializable column geometry + editable time span for column-time editing. */
@Serializable
data class PersistedColumnModel(
    val index: Int,
    val kind: String,
    val startTime: String = "",
    val endTime: String = "",
    val startTimeMinutes: Int? = null,
    val endTimeMinutes: Int? = null,
    val x0: Double,
    val x1: Double,
    val headerText: String,
    val warnings: List<PersistedScanWarning> = emptyList(),
)

/** Serializable editable override for a column's start/end time in minutes since midnight. */
@Serializable
data class PersistedColumnTimeOverride(
    val startTimeMinutes: Int,
    val endTimeMinutes: Int,
)

/** Serializable summary of one chart discovered inside a multi-chart vector PDF. */
@Serializable
data class PersistedChartSummary(
    val chartIndex: Int,
    val title: String,
    val pdfPages: List<Int>,
    val isSingleSection: Boolean,
    val sections: List<PersistedDetectedSection>,
    val columns: List<PersistedColumnModel>,
    val headerWarnings: List<PersistedScanWarning> = emptyList(),
    val usedRulelessFallback: Boolean = false,
)

/** Serializable confirm-section state allowing instant restore without re-detecting. */
@Serializable
data class PersistedConfirmState(
    val chartTitle: String,
    val isSingleSection: Boolean,
    val sections: List<PersistedDetectedSection>,
    val selectedSection: PersistedDetectedSection? = null,
    val selectedBatch: String? = null,
    val customFilter: String = "",
    val pageCount: Int = 1,
    val selectedChartIndex: Int = 0,
    val availableCharts: List<PersistedChartSummary> = emptyList(),
)

/** Serializable subject draft inside [PersistedReviewState]. */
@Serializable
data class PersistedSubjectDraft(
    val draftId: String,
    val code: String? = null,
    val name: String,
    val instructorName: String? = null,
    val colorArgb: Long,
    val matchedExistingId: String? = null,
    val isIncluded: Boolean = true,
)

/** Serializable slot draft inside [PersistedReviewState]. */
@Serializable
data class PersistedSlotDraft(
    val draftId: String,
    val subjectDraftId: String,
    val subjectName: String,
    val componentType: String? = null,
    val rawComponentType: String? = null,
    val units: Int = 1,
    val hasExplicitUnitsOverride: Boolean = false,
    val dayOfWeek: Int,
    val startTimeMinutes: Int,
    val endTimeMinutes: Int,
    val roomNumber: String? = null,
    val section: String? = null,
    val batch: String? = null,
    val instructor: String? = null,
    val confidence: String = Confidence.GREEN.name,
    val flags: List<String> = emptyList(),
    val provenance: PersistedProvenance? = null,
    val isDuplicateOfExisting: Boolean = false,
    val isDuplicateInDraft: Boolean = false,
    val overlapWarning: String? = null,
    val warningMessage: String? = null,
    val isIncluded: Boolean = true,
)

/** Serializable review state preserving all user edits across rotation and process death. */
@Serializable
data class PersistedReviewState(
    val subjects: List<PersistedSubjectDraft>,
    val slots: List<PersistedSlotDraft>,
    val warnings: List<String> = emptyList(),
    val structuredWarnings: List<PersistedScanWarning> = emptyList(),
    val baseWarnings: List<PersistedScanWarning> = emptyList(),
    val defaultLabUnits: Int = 1,
    val effectiveFromStart: Boolean = false,
    val importConfirmed: Boolean = false,
    val selectedChartIndex: Int = 0,
    val selectedChartTitle: String = "",
    val selectedSectionLabel: String? = null,
    val columns: List<PersistedColumnModel> = emptyList(),
    val headerWarnings: List<PersistedScanWarning> = emptyList(),
    val columnOverrides: Map<String, PersistedColumnTimeOverride> = emptyMap(),
    val repairErrorMessage: String? = null,
    val repairRetryAfterSec: Int? = null,
    val repairErrorIsDailyQuota: Boolean = false,
    val repairDegradedModel: String? = null,
    val repairedCellsCount: Int = 0,
    val hasManualEdits: Boolean = false,
)

/** Complete disk-persisted timetable scan session saved under `cacheDir/scan_sessions/<id>.json`. */
@Serializable
data class ScanSession(
    val sessionId: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val sourceMode: ScanSessionSourceMode = ScanSessionSourceMode.UNKNOWN,
    val sources: List<PersistedScanSource> = emptyList(),
    val pdfTempFilePath: String? = null,
    val pdfPageCount: Int = 0,
    val pipelinePhase: PersistedSessionPhase = PersistedSessionPhase.INIT,
    val errorMessage: String? = null,
    val errorCanRetry: Boolean = false,
    val charts: List<PersistedChartSummary> = emptyList(),
    val selectedChartIndex: Int = 0,
    val confirmState: PersistedConfirmState? = null,
    val reviewState: PersistedReviewState? = null,
    val columnOverrides: Map<String, PersistedColumnTimeOverride> = emptyMap(),
    val selectedLabWeightage: Int = 1,
    val completedScansCount: Int = 0,
)

/** Lightweight disk-backed session store for timetable scan state and user edits. */
interface ScanSessionStore {
    fun generateSessionId(): String = "scan_${UUID.randomUUID().toString().replace("-", "")}"

    fun create(
        sources: List<PersistedScanSource>,
        sessionId: String = generateSessionId(),
    ): ScanSession

    fun load(sessionId: String?): ScanSession?

    fun save(session: ScanSession)

    fun delete(sessionId: String?)

    suspend fun cleanupStale(maxAgeMs: Long = STALE_SESSION_MAX_AGE_MS) {}

    companion object {
        const val SESSIONS_DIR_NAME: String = "scan_sessions"
        const val STALE_SESSION_MAX_AGE_MS: Long = 7L * 24L * 60L * 60L * 1000L
        private val VALID_SESSION_ID_REGEX = Regex("""^[A-Za-z0-9_-]{4,64}$""")

        fun isValidSessionId(sessionId: String?): Boolean {
            if (sessionId.isNullOrBlank()) return false
            return VALID_SESSION_ID_REGEX.matches(sessionId)
        }
    }
}

/**
 * Atomic JSON file-backed [ScanSessionStore] rooted strictly inside `cacheDir/scan_sessions`.
 */
@Singleton
class FileScanSessionStore private constructor(
    private val sessionsDir: File,
) : ScanSessionStore {

    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(File(context.cacheDir, ScanSessionStore.SESSIONS_DIR_NAME))

    /** Direct directory constructor for JVM / Robolectric unit tests. */
    constructor(directory: File, unusedMarker: Boolean = true) : this(directory)

    private val lock = Any()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun create(
        sources: List<PersistedScanSource>,
        sessionId: String,
    ): ScanSession {
        require(ScanSessionStore.isValidSessionId(sessionId)) { "Invalid sessionId: $sessionId" }
        val now = System.currentTimeMillis()
        val session = ScanSession(
            sessionId = sessionId,
            createdAtMillis = now,
            updatedAtMillis = now,
            sources = sources,
            pipelinePhase = PersistedSessionPhase.INIT,
        )
        save(session)
        return session
    }

    override fun load(sessionId: String?): ScanSession? {
        if (!ScanSessionStore.isValidSessionId(sessionId)) return null
        val target = resolveSessionFile(sessionId!!) ?: return null
        synchronized(lock) {
            if (!target.isFile) return null
            return runCatching {
                val raw = target.readText(Charsets.UTF_8)
                if (raw.isBlank()) return null
                json.decodeFromString<ScanSession>(raw).takeIf { it.sessionId == sessionId }
            }.getOrNull()
        }
    }

    override fun save(session: ScanSession) {
        if (!ScanSessionStore.isValidSessionId(session.sessionId)) return
        val target = resolveSessionFile(session.sessionId) ?: return
        synchronized(lock) {
            if (!sessionsDir.exists()) {
                sessionsDir.mkdirs()
            }
            val stamped = session.copy(updatedAtMillis = System.currentTimeMillis())
            val encoded = json.encodeToString(stamped)
            val tmpFile = File(sessionsDir, "${session.sessionId}.json.tmp")
            runCatching {
                tmpFile.writeText(encoded, Charsets.UTF_8)
                if (!tmpFile.renameTo(target)) {
                    target.writeText(encoded, Charsets.UTF_8)
                    tmpFile.delete()
                }
            }.onFailure {
                runCatching { tmpFile.delete() }
            }
        }
    }

    override fun delete(sessionId: String?) {
        if (!ScanSessionStore.isValidSessionId(sessionId)) return
        val target = resolveSessionFile(sessionId!!) ?: return
        synchronized(lock) {
            runCatching { target.delete() }
            runCatching { File(sessionsDir, "$sessionId.json.tmp").delete() }
        }
    }

    override suspend fun cleanupStale(maxAgeMs: Long): Unit = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (!sessionsDir.isDirectory) return@withContext
            val cutoff = System.currentTimeMillis() - maxAgeMs
            sessionsDir.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() <= cutoff) {
                    runCatching { file.delete() }
                }
            }
            Unit
        }
    }

    private fun resolveSessionFile(sessionId: String): File? {
        val dirCanonical = runCatching { sessionsDir.canonicalFile }.getOrNull() ?: return null
        val file = File(dirCanonical, "$sessionId.json")
        val fileCanonical = runCatching { file.canonicalFile }.getOrNull() ?: return null
        return if (fileCanonical.parentFile == dirCanonical) fileCanonical else null
    }
}

/** In-memory [ScanSessionStore] handy for focused unit tests that don't touch disk. */
class InMemoryScanSessionStore : ScanSessionStore {
    private val map = ConcurrentHashMap<String, ScanSession>()

    override fun create(
        sources: List<PersistedScanSource>,
        sessionId: String,
    ): ScanSession {
        require(ScanSessionStore.isValidSessionId(sessionId)) { "Invalid sessionId: $sessionId" }
        val now = System.currentTimeMillis()
        val session = ScanSession(
            sessionId = sessionId,
            createdAtMillis = now,
            updatedAtMillis = now,
            sources = sources,
            pipelinePhase = PersistedSessionPhase.INIT,
        )
        map[sessionId] = session
        return session
    }

    override fun load(sessionId: String?): ScanSession? {
        if (!ScanSessionStore.isValidSessionId(sessionId)) return null
        return map[sessionId]
    }

    override fun save(session: ScanSession) {
        if (!ScanSessionStore.isValidSessionId(session.sessionId)) return
        map[session.sessionId] = session.copy(updatedAtMillis = System.currentTimeMillis())
    }

    override fun delete(sessionId: String?) {
        if (!ScanSessionStore.isValidSessionId(sessionId)) return
        map.remove(sessionId)
    }
}

// -----------------------------------------------------------------------------
// Domain <-> Session DTO Mappers
// -----------------------------------------------------------------------------

fun DetectedSection.toPersisted(): PersistedDetectedSection = PersistedDetectedSection(
    label = label,
    code = code,
    batches = batches,
)

fun PersistedDetectedSection.toDomain(): DetectedSection = DetectedSection(
    label = label,
    code = code,
    batches = batches,
)

fun NormalizedBBox.toPersisted(): PersistedBBox = PersistedBBox(
    x0 = x0,
    y0 = y0,
    x1 = x1,
    y1 = y1,
)

fun PersistedBBox.toDomain(): NormalizedBBox = NormalizedBBox(
    x0 = x0,
    y0 = y0,
    x1 = x1,
    y1 = y1,
)

fun Provenance.toPersisted(): PersistedProvenance = PersistedProvenance(
    page = page,
    cellRef = cellRef,
    bbox = bbox?.toPersisted(),
    rawText = rawText,
)

fun PersistedProvenance.toDomain(): Provenance = Provenance(
    page = page,
    cellRef = cellRef,
    bbox = bbox?.toDomain(),
    rawText = rawText,
)

fun ScanWarning.toPersisted(): PersistedScanWarning = PersistedScanWarning(
    flag = flag?.name,
    message = message,
    severity = severity.name,
    cellRef = cellRef,
)

fun PersistedScanWarning.toDomain(): ScanWarning = ScanWarning(
    flag = flag?.let { name -> runCatching { ScanFlag.valueOf(name) }.getOrNull() },
    message = message,
    severity = runCatching { Confidence.valueOf(severity) }.getOrDefault(Confidence.AMBER),
    cellRef = cellRef,
)

fun ColumnModel.toPersisted(): PersistedColumnModel = PersistedColumnModel(
    index = index,
    kind = kind.name,
    startTime = startTime,
    endTime = endTime,
    startTimeMinutes = startTimeMinutes,
    endTimeMinutes = endTimeMinutes,
    x0 = x0,
    x1 = x1,
    headerText = headerText,
    warnings = warnings.map { it.toPersisted() },
)

fun PersistedColumnModel.toDomain(): ColumnModel = ColumnModel(
    index = index,
    kind = runCatching { ColumnKind.valueOf(kind) }.getOrDefault(ColumnKind.SLOT),
    startTime = startTime,
    endTime = endTime,
    startTimeMinutes = startTimeMinutes,
    endTimeMinutes = endTimeMinutes,
    x0 = x0,
    x1 = x1,
    headerText = headerText,
    warnings = warnings.map { it.toDomain() },
)

fun ImportedSubjectDraft.toPersisted(): PersistedSubjectDraft = PersistedSubjectDraft(
    draftId = draftId,
    code = code,
    name = name,
    instructorName = instructorName,
    colorArgb = colorArgb,
    matchedExistingId = (matchStatus as? SubjectMatchStatus.MatchedExisting)?.existingId,
    isIncluded = isIncluded,
)

fun PersistedSubjectDraft.toDomain(): ImportedSubjectDraft = ImportedSubjectDraft(
    draftId = draftId,
    code = code,
    name = name,
    instructorName = instructorName,
    colorArgb = colorArgb,
    matchStatus = if (matchedExistingId != null) {
        SubjectMatchStatus.MatchedExisting(matchedExistingId)
    } else {
        SubjectMatchStatus.NewSubject
    },
    isIncluded = isIncluded,
)

fun ImportedSlotDraft.toPersisted(): PersistedSlotDraft = PersistedSlotDraft(
    draftId = draftId,
    subjectDraftId = subjectDraftId,
    subjectName = subjectName,
    componentType = componentType?.name,
    rawComponentType = rawComponentType,
    units = units,
    hasExplicitUnitsOverride = hasExplicitUnitsOverride,
    dayOfWeek = dayOfWeek,
    startTimeMinutes = startTimeMinutes,
    endTimeMinutes = endTimeMinutes,
    roomNumber = roomNumber,
    section = section,
    batch = batch,
    instructor = instructor,
    confidence = confidence.name,
    flags = flags.map { it.name },
    provenance = provenance?.toPersisted(),
    isDuplicateOfExisting = isDuplicateOfExisting,
    isDuplicateInDraft = isDuplicateInDraft,
    overlapWarning = overlapWarning,
    warningMessage = warningMessage,
    isIncluded = isIncluded,
)

fun PersistedSlotDraft.toDomain(): ImportedSlotDraft = ImportedSlotDraft(
    draftId = draftId,
    subjectDraftId = subjectDraftId,
    subjectName = subjectName,
    componentType = componentType?.let { name -> runCatching { ComponentType.valueOf(name) }.getOrNull() },
    rawComponentType = rawComponentType,
    units = units,
    hasExplicitUnitsOverride = hasExplicitUnitsOverride,
    dayOfWeek = dayOfWeek,
    startTimeMinutes = startTimeMinutes,
    endTimeMinutes = endTimeMinutes,
    roomNumber = roomNumber,
    section = section,
    batch = batch,
    instructor = instructor,
    confidence = runCatching { Confidence.valueOf(confidence) }.getOrDefault(Confidence.GREEN),
    flags = flags.mapNotNull { name -> runCatching { ScanFlag.valueOf(name) }.getOrNull() }.toSet(),
    provenance = provenance?.toDomain(),
    isDuplicateOfExisting = isDuplicateOfExisting,
    isDuplicateInDraft = isDuplicateInDraft,
    overlapWarning = overlapWarning,
    warningMessage = warningMessage,
    isIncluded = isIncluded,
)
