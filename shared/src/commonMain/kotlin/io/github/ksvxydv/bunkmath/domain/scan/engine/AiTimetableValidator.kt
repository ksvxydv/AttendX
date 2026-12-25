package io.github.ksvxydv.bunkmath.domain.scan.engine

import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.scan.AiTimetablePayload
import io.github.ksvxydv.bunkmath.domain.scan.CellGrid
import io.github.ksvxydv.bunkmath.domain.scan.ChartMetadata
import io.github.ksvxydv.bunkmath.domain.scan.ColumnKind
import io.github.ksvxydv.bunkmath.domain.scan.ColumnModel
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.ParsedSlot
import io.github.ksvxydv.bunkmath.domain.scan.ParsedSubject
import io.github.ksvxydv.bunkmath.domain.scan.Provenance
import io.github.ksvxydv.bunkmath.domain.scan.RoomNameSanitizer
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanResult
import io.github.ksvxydv.bunkmath.domain.scan.ScanWarning
import io.github.ksvxydv.bunkmath.domain.scan.SubjectNameNormalizer

/**
 * Pure-Kotlin deterministic post-validator for Tier-2 AI Vision (`parse-timetable-image`) outputs.
 *
 * Non-negotiable safety invariants (`silentWrongCount = 0`):
 * - NEVER emits [Confidence.GREEN]: AI-parsed slots are capped at [Confidence.AMBER].
 * - Invalid day (`!in 1..7`), invalid/inverted time (`start < 0 || start >= end || end > 1440`),
 *   unknown component type, or overlapping slots within the same day/batch are forced to [Confidence.RED].
 * - Every slot carries [ScanFlag.AI_VISION_PARSED] (and [ScanFlag.DEGRADED_MODEL] when `degraded == true`).
 * - Strips `Room:` / `Prof.` prefixes cleanly, expands faculty initials case-insensitively,
 *   skips non-academic blocks (`EAA-B`, `Lunch`), reconciles abbreviated subject names via
 *   [SubjectNameNormalizer], and merges consecutive identical slots (keeping `LHC4` ≠ `LH4` separate!).
 */
object AiTimetableValidator {

    /** Validates and converts an [AiTimetablePayload] into a safe [ScanResult]. */
    fun validate(
        payload: AiTimetablePayload,
        degraded: Boolean = false,
        defaultLabUnits: Int = 1,
    ): ScanResult {
        val warnings = mutableListOf<ScanWarning>()
        if (degraded) {
            warnings.add(
                ScanWarning(
                    flag = ScanFlag.DEGRADED_MODEL,
                    message = "Parsed using a fallback AI model — verify all classes before importing.",
                    severity = Confidence.AMBER,
                ),
            )
        } else {
            warnings.add(
                ScanWarning(
                    flag = ScanFlag.AI_VISION_PARSED,
                    message = "Parsed with AI Vision — please verify classes before importing.",
                    severity = Confidence.AMBER,
                ),
            )
        }

        // Build case-insensitive faculty lookup map from AI-extracted faculty directory.
        val facultyMap = LinkedHashMap<String, String>()
        for (f in payload.faculty) {
            val k = f.key.trim()
            val v = f.fullName.trim()
            if (k.isNotEmpty() && v.isNotEmpty()) {
                facultyMap[k] = v
            }
        }
        fun expandInstructor(raw: String?): String? {
            val cleaned = RoomNameSanitizer.sanitizeInstructorCellPrefix(raw) ?: return null
            facultyMap[cleaned]?.let { return it }
            return facultyMap.entries.firstOrNull { (k, _) -> k.equals(cleaned, ignoreCase = true) }?.value
                ?: cleaned
        }

        // Canonical subject catalog (merging shortName/abbreviations cleanly while keeping code if provided).
        val subjectCatalog = mutableListOf<ParsedSubject>()
        fun registerOrResolveSubject(code: String?, name: String): Pair<String, String> {
            val cleanCode = code?.trim().orEmpty()
            val cleanName = SubjectNameNormalizer.stripComponentSuffix(name).ifEmpty { name.trim() }
            val existingIdx = subjectCatalog.indexOfFirst { existing ->
                (cleanCode.isNotEmpty() && existing.code.equals(cleanCode, ignoreCase = true)) ||
                    (cleanCode.isEmpty() && existing.code.isEmpty() && SubjectNameNormalizer.areEquivalent(existing.name, cleanName)) ||
                    SubjectNameNormalizer.areEquivalent(existing.name, cleanName)
            }
            return if (existingIdx >= 0) {
                val existing = subjectCatalog[existingIdx]
                val mergedCode = existing.code.ifEmpty { cleanCode }
                val mergedName = SubjectNameNormalizer.preferDisplayName(existing.name, cleanName)
                subjectCatalog[existingIdx] = existing.copy(code = mergedCode, name = mergedName)
                mergedCode to mergedName
            } else {
                subjectCatalog.add(
                    ParsedSubject(
                        code = cleanCode,
                        name = cleanName,
                        flags = if (degraded) setOf(ScanFlag.AI_VISION_PARSED, ScanFlag.DEGRADED_MODEL) else setOf(ScanFlag.AI_VISION_PARSED),
                        confidence = Confidence.AMBER,
                    ),
                )
                cleanCode to cleanName
            }
        }

        for (subj in payload.subjects) {
            if (SubjectNameNormalizer.isNonAcademicActivity(subj.name)) continue
            registerOrResolveSubject(subj.code, subj.name)
        }

        // Validate columns and convert to ColumnModel list.
        val validColumns = payload.columns
            .filter { it.startMinutes in 0..1439 && it.endMinutes in (it.startMinutes + 1)..1440 }
            .sortedBy { it.startMinutes }
            .mapIndexed { idx, col ->
                ColumnModel(
                    index = idx + 1,
                    kind = if (col.isLunch) ColumnKind.LUNCH else ColumnKind.SLOT,
                    startTime = HeaderTimeParser.formatMinutes(col.startMinutes),
                    endTime = HeaderTimeParser.formatMinutes(col.endMinutes),
                    startTimeMinutes = col.startMinutes,
                    endTimeMinutes = col.endMinutes,
                    x0 = 0.0,
                    x1 = 0.0,
                    headerText = if (col.isLunch) "LUNCH" else "${HeaderTimeParser.formatMinutes(col.startMinutes)}-${HeaderTimeParser.formatMinutes(col.endMinutes)}",
                )
            }

        // Validate individual slots.
        val validatedRawSlots = mutableListOf<ParsedSlot>()
        for ((idx, raw) in payload.slots.withIndex()) {
            if (SubjectNameNormalizer.isNonAcademicActivity(raw.subjectName) ||
                SubjectNameNormalizer.isNonAcademicActivity(raw.rawText)
            ) {
                continue
            }

            val flags = LinkedHashSet<ScanFlag>()
            flags.add(ScanFlag.AI_VISION_PARSED)
            if (degraded) flags.add(ScanFlag.DEGRADED_MODEL)

            var forceRed = false
            val dayValid = raw.dayOfWeek in 1..7
            val timeValid = raw.startMinutes in 0..1439 && raw.endMinutes in (raw.startMinutes + 1)..1440

            if (!dayValid || !timeValid) {
                flags.add(ScanFlag.HEADER_TIME_ANOMALY)
                forceRed = true
                warnings.add(
                    ScanWarning(
                        flag = ScanFlag.HEADER_TIME_ANOMALY,
                        message = "AI Vision slot '${raw.subjectName}' had invalid day/time (${raw.dayOfWeek} ${raw.startMinutes}-${raw.endMinutes}).",
                        severity = Confidence.RED,
                        cellRef = "ai_slot_${idx + 1}",
                    ),
                )
            }

            val componentType = parseComponentTypeOrNull(raw.componentTypeRaw)
            if (componentType == null) {
                flags.add(ScanFlag.UNKNOWN_COMPONENT_TYPE)
                forceRed = true
            }

            val room = RoomNameSanitizer.sanitize(raw.room).orEmpty()
            val instructor = expandInstructor(raw.instructor)
            val batch = raw.batch?.trim()?.takeIf { it.isNotEmpty() }
            val (resolvedCode, resolvedName) = registerOrResolveSubject(raw.subjectCode, raw.subjectName)

            val isLowHint = raw.confidenceHint.equals("LOW", ignoreCase = true)
            if (isLowHint) {
                flags.add(ScanFlag.OCR_DEGRADED)
            }

            // Non-negotiable confidence cap: AI Vision slots are NEVER GREEN.
            val confidence = if (forceRed) Confidence.RED else Confidence.AMBER
            val safeDay = raw.dayOfWeek.coerceIn(1, 7)
            val safeStart = raw.startMinutes.coerceIn(0, 1439)
            val safeEnd = if (timeValid) raw.endMinutes else (safeStart + 60).coerceAtMost(1440)

            validatedRawSlots.add(
                ParsedSlot(
                    subjectCode = resolvedCode,
                    subjectName = resolvedName,
                    componentTypeRaw = when (componentType) {
                        ComponentType.LECTURE -> "L"
                        ComponentType.TUTORIAL -> "T"
                        ComponentType.LAB -> "P"
                        null -> raw.componentTypeRaw.trim()
                    },
                    componentType = componentType,
                    dayOfWeek = safeDay,
                    startTime = HeaderTimeParser.formatMinutes(safeStart),
                    endTime = HeaderTimeParser.formatMinutes(safeEnd),
                    room = room,
                    section = null,
                    batch = batch,
                    instructor = instructor,
                    units = null,
                    confidence = confidence,
                    flags = flags,
                    provenance = Provenance(
                        page = 1,
                        cellRef = "ai_slot_${idx + 1}",
                        bbox = null,
                        rawText = raw.rawText.ifBlank { raw.subjectName },
                    ),
                ),
            )
        }

        // Sort and merge consecutive identical slots (preserving LHC4 != LH4 separation!).
        val sorted = validatedRawSlots.sortedWith(
            compareBy(
                { it.dayOfWeek },
                { parseHHmm(it.startTime) },
                { parseHHmm(it.endTime) },
                { it.subjectCode },
                { SubjectNameNormalizer.canonicalKey(it.subjectName) },
                { it.batch.orEmpty() },
                { it.room },
            ),
        )
        val merged = SlotAssembler.mergeContiguousIdenticalSlots(sorted, defaultLabUnits).toMutableList()

        // Detect overlaps within the same day & batch/section and force both overlapping slots to RED.
        var overlapDetected = false
        for (i in merged.indices) {
            for (j in i + 1 until merged.size) {
                val a = merged[i]
                val b = merged[j]
                if (a.dayOfWeek != b.dayOfWeek) continue
                if (!sameBatchOrUnbatched(a.batch, b.batch)) continue
                val sa = parseHHmm(a.startTime)
                val ea = parseHHmm(a.endTime)
                val sb = parseHHmm(b.startTime)
                val eb = parseHHmm(b.endTime)
                if (sa < eb && sb < ea) {
                    overlapDetected = true
                    merged[i] = a.copy(
                        confidence = Confidence.RED,
                        flags = a.flags + ScanFlag.TIME_OVERLAP,
                    )
                    merged[j] = b.copy(
                        confidence = Confidence.RED,
                        flags = b.flags + ScanFlag.TIME_OVERLAP,
                    )
                }
            }
        }
        if (overlapDetected) {
            warnings.add(
                ScanWarning(
                    flag = ScanFlag.TIME_OVERLAP,
                    message = "AI Vision returned overlapping classes on the same day — review flagged RED slots.",
                    severity = Confidence.RED,
                ),
            )
        }

        // Keep only subjects referenced by at least one valid slot (avoids phantom legend-only entries).
        val finalSubjects = subjectCatalog.filter { subj ->
            merged.any { slot ->
                (subj.code.isNotEmpty() && slot.subjectCode.equals(subj.code, ignoreCase = true)) ||
                    SubjectNameNormalizer.areEquivalent(subj.name, slot.subjectName)
            }
        }

        val cellGrid = CellGrid(
            pageCount = 1,
            columns = validColumns,
            rows = emptyList(),
            facultyByInitials = facultyMap,
            legendByCourse = emptyMap(),
            headerWarnings = warnings,
        )

        return ScanResult(
            metadata = ChartMetadata(
                chartTitle = payload.title.ifBlank { "AI Vision Timetable" },
                isSingleSection = true,
                pageCount = 1,
                sourceKind = "ai_vision_image",
            ),
            sections = emptyList(),
            subjects = finalSubjects,
            slots = merged,
            draftSlots = emptyList(),
            cellGrid = cellGrid,
            warnings = warnings.distinctBy { it.flag to it.message },
        )
    }

    private fun parseComponentTypeOrNull(raw: String): ComponentType? = when (raw.trim().uppercase()) {
        "LECTURE", "L", "LEC" -> ComponentType.LECTURE
        "LAB", "PRACTICAL", "P", "PRAC" -> ComponentType.LAB
        "TUTORIAL", "T", "TUT" -> ComponentType.TUTORIAL
        else -> null
    }

    private fun sameBatchOrUnbatched(a: String?, b: String?): Boolean {
        val na = a?.trim().orEmpty().uppercase()
        val nb = b?.trim().orEmpty().uppercase()
        return na.isEmpty() || nb.isEmpty() || na == nb
    }

    private fun parseHHmm(value: String): Int {
        val parts = value.split(':')
        if (parts.size != 2) return 0
        val h = parts[0].toIntOrNull() ?: 0
        val m = parts[1].toIntOrNull() ?: 0
        return h * 60 + m
    }
}
