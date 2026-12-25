package io.github.ksvxydv.bunkmath.domain

import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.domain.scan.Confidence
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSlotDraft
import io.github.ksvxydv.bunkmath.domain.scan.ImportedSubjectDraft
import io.github.ksvxydv.bunkmath.domain.scan.Provenance
import io.github.ksvxydv.bunkmath.domain.scan.ReviewAnalyzer
import io.github.ksvxydv.bunkmath.domain.scan.RoomNameSanitizer
import io.github.ksvxydv.bunkmath.domain.scan.ScanFlag
import io.github.ksvxydv.bunkmath.domain.scan.ScanResult
import io.github.ksvxydv.bunkmath.domain.scan.ScanWarning
import io.github.ksvxydv.bunkmath.domain.scan.SlotKey
import io.github.ksvxydv.bunkmath.domain.scan.SubjectMatchStatus
import io.github.ksvxydv.bunkmath.domain.scan.SubjectNameNormalizer
import io.github.ksvxydv.bunkmath.domain.scan.TimetableImportPlan
import io.github.ksvxydv.bunkmath.domain.scan.effectiveUnits

/**
 * Pure-Kotlin mapper that deduplicates scanned subjects against existing semester subjects,
 * normalizes and validates weekly slots, merges contiguous practical/lab sessions, flags
 * unknown component types without silent coercion, and delegates live duplicate/overlap math
 * to [ReviewAnalyzer].
 */
object TimetableImportMapper {

    /** Pure-Kotlin mirror of BunkMath's curated subject accent palette (ARGB longs). */
    val DefaultSubjectPalette: List<Long> = listOf(
        0xFF38BDF8L,
        0xFF6366F1L,
        0xFF8B7BFFL,
        0xFF34D399L,
        0xFF2E7D32L,
        0xFF0288D1L,
        0xFFEE3028L,
        0xFFEF6C00L,
        0xFFD84315L,
        0xFFAD1457L,
        0xFF6A1B9AL,
    )

    private val TIME_24H_REGEX = Regex("""^(\d{1,2})[:.](\d{2})(?::\d{2})?$""")
    private val TIME_12H_REGEX = Regex("""^(\d{1,2})(?:[:.](\d{2}))?\s*([AaPp])\.?[Mm]\.?$""")

    private data class ValidatedRawSlot(
        val originalIndex: Int,
        val subjectCode: String,
        val subjectName: String,
        val componentType: ComponentType?,
        val rawComponentType: String,
        val dayOfWeek: Int,
        val startTimeMinutes: Int,
        val endTimeMinutes: Int,
        val room: String?,
        val section: String?,
        val batch: String?,
        val instructor: String?,
        val explicitUnits: Int?,
        val confidence: Confidence,
        val flags: Set<ScanFlag>,
        val provenance: Provenance?,
    )

    private class PendingCandidate(
        var code: String?,
        var name: String,
        var instructor: String?,
        var hasExplicitName: Boolean,
        val codeAliases: LinkedHashSet<String> = LinkedHashSet(),
        val nameAliases: LinkedHashSet<String> = LinkedHashSet(),
    )

    fun map(
        extracted: ScanResult,
        existingSubjects: List<Subject>,
        existingSlots: List<TimetableSlot>,
        referenceEpochDay: Long? = null,
        defaultLabUnits: Int = 1,
        colorPalette: List<Long> = DefaultSubjectPalette,
    ): TimetableImportPlan {
        val sanitizedDefaultLabUnits = sanitizeDefaultLabUnits(defaultLabUnits)
        val palette = colorPalette.ifEmpty { DefaultSubjectPalette }
        val activeExistingSubjects = existingSubjects.filter { !it.isArchived }

        val usedColors = activeExistingSubjects.mapTo(mutableSetOf()) { it.colorArgb }
        var paletteCursor = 0

        fun nextDistinctColor(): Long {
            val unused = palette.firstOrNull { it !in usedColors }
            val chosen = unused ?: palette[paletteCursor % palette.size]
            paletteCursor++
            usedColors.add(chosen)
            return chosen
        }

        // Build lookup maps for existing subjects (normalized code first, then normalized name)
        val existingByCode = LinkedHashMap<String, Subject>()
        val existingByName = LinkedHashMap<String, Subject>()
        for (subject in activeExistingSubjects) {
            val normCode = normalizeCode(subject.code)
            if (normCode.isNotEmpty() && normCode !in existingByCode) {
                existingByCode[normCode] = subject
            }
            val normName = normalizeName(subject.name)
            if (normName.isNotEmpty() && normName !in existingByName) {
                existingByName[normName] = subject
            }
        }

        // Validate slots upfront so invalid/dropped slots never synthesize phantom subjects
        val validRawSlots = ArrayList<ValidatedRawSlot>(extracted.slots.size)
        var droppedInvalidSlots = 0
        for ((index, rawSlot) in extracted.slots.withIndex()) {
            if (rawSlot.dayOfWeek !in 1..7) {
                droppedInvalidSlots++
                continue
            }
            val startMinutes = parseTimeToMinutes(rawSlot.startTime, allow2400 = false)
            val endMinutes = parseTimeToMinutes(rawSlot.endTime, allow2400 = true)
            if (startMinutes == null || endMinutes == null || endMinutes <= startMinutes) {
                droppedInvalidSlots++
                continue
            }
            if (rawSlot.subjectName.isBlank() && rawSlot.subjectCode.isBlank()) {
                droppedInvalidSlots++
                continue
            }
            val resolvedType = rawSlot.componentType ?: parseComponentTypeOrNull(rawSlot.componentTypeRaw)
            val slotFlags = rawSlot.flags.toMutableSet()
            val slotConfidence = if (resolvedType == null) {
                slotFlags.add(ScanFlag.UNKNOWN_COMPONENT_TYPE)
                Confidence.RED
            } else {
                rawSlot.confidence
            }
            validRawSlots.add(
                ValidatedRawSlot(
                    originalIndex = index,
                    subjectCode = rawSlot.subjectCode,
                    subjectName = rawSlot.subjectName,
                    componentType = resolvedType,
                    rawComponentType = rawSlot.componentTypeRaw.trim(),
                    dayOfWeek = rawSlot.dayOfWeek,
                    startTimeMinutes = startMinutes,
                    endTimeMinutes = endMinutes,
                    room = RoomNameSanitizer.sanitize(rawSlot.room),
                    section = rawSlot.section?.let(::cleanSingleLine)?.ifEmpty { null },
                    batch = rawSlot.batch?.let(::cleanSingleLine)?.ifEmpty { null },
                    instructor = rawSlot.instructor?.let(::cleanSingleLine)?.ifEmpty { null },
                    explicitUnits = rawSlot.units?.takeIf { it in 1..3 },
                    confidence = slotConfidence,
                    flags = slotFlags,
                    provenance = rawSlot.provenance,
                ),
            )
        }

        // Stage 1: Merge duplicate subjects across extracted.subjects[] and valid slots
        val pendingCandidates = ArrayList<PendingCandidate>()
        val pendingByCode = LinkedHashMap<String, PendingCandidate>()
        val pendingByName = LinkedHashMap<String, PendingCandidate>()

        fun mergeCandidate(
            rawCode: String,
            rawName: String,
            rawInstructor: String,
            isExplicitSubject: Boolean,
        ) {
            val cleanedCode = cleanSingleLine(rawCode).ifEmpty { null }
            val cleanedName = cleanSingleLine(rawName).ifEmpty { cleanedCode.orEmpty() }
            if (cleanedName.isEmpty()) return

            val cleanedInstructor = cleanSingleLine(rawInstructor).ifEmpty { null }
            val normCode = normalizeCode(cleanedCode)
            val normName = normalizeName(cleanedName)

            val existing = (if (normCode.isNotEmpty()) pendingByCode[normCode] else null)
                ?: (if (normName.isNotEmpty()) pendingByName[normName] else null)
                ?: if (cleanedCode == null && cleanedName.isNotEmpty()) {
                    pendingCandidates.firstOrNull { cand ->
                        SubjectNameNormalizer.areEquivalent(cand.name, cleanedName)
                    }
                } else if (cleanedName.isNotEmpty()) {
                    pendingCandidates.firstOrNull { cand ->
                        cand.code == null && SubjectNameNormalizer.areEquivalent(cand.name, cleanedName)
                    }
                } else {
                    null
                }

            if (existing != null) {
                if (existing.code == null && cleanedCode != null) {
                    existing.code = cleanedCode
                }
                if (!existing.hasExplicitName && isExplicitSubject && cleanSingleLine(rawName).isNotEmpty()) {
                    existing.name = cleanedName
                    existing.hasExplicitName = true
                } else if (existing.code == null && cleanedCode == null) {
                    val preferred = SubjectNameNormalizer.preferDisplayName(existing.name, cleanedName)
                    if (preferred.isNotEmpty()) {
                        existing.name = preferred
                    }
                }
                if (existing.instructor == null && cleanedInstructor != null) {
                    existing.instructor = cleanedInstructor
                }
                if (normCode.isNotEmpty()) {
                    existing.codeAliases.add(normCode)
                    if (normCode !in pendingByCode) pendingByCode[normCode] = existing
                }
                if (normName.isNotEmpty()) {
                    existing.nameAliases.add(normName)
                    if (normName !in pendingByName) pendingByName[normName] = existing
                }
            } else {
                val created = PendingCandidate(
                    code = cleanedCode,
                    name = cleanedName,
                    instructor = cleanedInstructor,
                    hasExplicitName = isExplicitSubject && cleanSingleLine(rawName).isNotEmpty(),
                )
                if (normCode.isNotEmpty()) {
                    created.codeAliases.add(normCode)
                    pendingByCode[normCode] = created
                }
                if (normName.isNotEmpty()) {
                    created.nameAliases.add(normName)
                    pendingByName[normName] = created
                }
                pendingCandidates.add(created)
            }
        }

        for (subject in extracted.subjects) {
            mergeCandidate(
                rawCode = subject.code,
                rawName = subject.name,
                rawInstructor = subject.instructor,
                isExplicitSubject = true,
            )
        }
        for (slot in validRawSlots) {
            mergeCandidate(
                rawCode = slot.subjectCode,
                rawName = slot.subjectName.ifBlank { slot.subjectCode },
                rawInstructor = slot.instructor.orEmpty(),
                isExplicitSubject = false,
            )
        }

        // Stage 2: Resolve merged candidates against existing semester subjects
        val subjectDrafts = ArrayList<ImportedSubjectDraft>()
        val draftByCode = LinkedHashMap<String, ImportedSubjectDraft>()
        val draftByName = LinkedHashMap<String, ImportedSubjectDraft>()
        val draftByExistingId = LinkedHashMap<String, ImportedSubjectDraft>()

        fun registerDraftAliases(
            draft: ImportedSubjectDraft,
            codeAliases: Collection<String>,
            nameAliases: Collection<String>,
        ) {
            for (alias in codeAliases) {
                if (alias.isNotEmpty()) draftByCode[alias] = draft
            }
            for (alias in nameAliases) {
                if (alias.isNotEmpty()) draftByName[alias] = draft
            }
        }

        for (candidate in pendingCandidates) {
            val matchedExisting = candidate.codeAliases.firstNotNullOfOrNull { existingByCode[it] }
                ?: candidate.nameAliases.firstNotNullOfOrNull { existingByName[it] }

            if (matchedExisting != null) {
                val existingDraft = draftByExistingId[matchedExisting.id]
                if (existingDraft != null) {
                    registerDraftAliases(existingDraft, candidate.codeAliases, candidate.nameAliases)
                    continue
                }
                val draft = ImportedSubjectDraft(
                    draftId = "subj_${subjectDrafts.size + 1}",
                    code = matchedExisting.code ?: candidate.code,
                    name = matchedExisting.name,
                    instructorName = matchedExisting.instructorName ?: candidate.instructor,
                    colorArgb = matchedExisting.colorArgb,
                    matchStatus = SubjectMatchStatus.MatchedExisting(matchedExisting.id),
                    isIncluded = true,
                )
                subjectDrafts.add(draft)
                draftByExistingId[matchedExisting.id] = draft
                registerDraftAliases(
                    draft = draft,
                    codeAliases = candidate.codeAliases + listOfNotNull(normalizeCode(matchedExisting.code).takeIf { it.isNotEmpty() }),
                    nameAliases = candidate.nameAliases + listOfNotNull(normalizeName(matchedExisting.name).takeIf { it.isNotEmpty() }),
                )
            } else {
                val draft = ImportedSubjectDraft(
                    draftId = "subj_${subjectDrafts.size + 1}",
                    code = candidate.code,
                    name = candidate.name,
                    instructorName = candidate.instructor,
                    colorArgb = nextDistinctColor(),
                    matchStatus = SubjectMatchStatus.NewSubject,
                    isIncluded = true,
                )
                subjectDrafts.add(draft)
                registerDraftAliases(draft, candidate.codeAliases, candidate.nameAliases)
            }
        }

        val subjectByDraftId = subjectDrafts.associateBy { it.draftId }
        val normalizedSlots = ArrayList<ImportedSlotDraft>(validRawSlots.size)

        for (rawSlot in validRawSlots) {
            val normSlotCode = normalizeCode(rawSlot.subjectCode)
            val normSlotName = normalizeName(rawSlot.subjectName)
            val owner = (if (normSlotCode.isNotEmpty()) draftByCode[normSlotCode] else null)
                ?: (if (normSlotName.isNotEmpty()) draftByName[normSlotName] else null)
                ?: (if (normSlotCode.isNotEmpty()) draftByName[normSlotCode.lowercase()] else null)
            if (owner == null) {
                droppedInvalidSlots++
                continue
            }

            val resolvedUnits = effectiveUnits(
                componentType = rawSlot.componentType,
                explicitUnits = rawSlot.explicitUnits,
                defaultLabUnits = sanitizedDefaultLabUnits,
            )

            normalizedSlots.add(
                ImportedSlotDraft(
                    draftId = "slot_${rawSlot.originalIndex + 1}",
                    subjectDraftId = owner.draftId,
                    subjectName = owner.name,
                    componentType = rawSlot.componentType,
                    rawComponentType = rawSlot.rawComponentType.ifEmpty { null },
                    units = resolvedUnits,
                    hasExplicitUnitsOverride = rawSlot.explicitUnits != null,
                    dayOfWeek = rawSlot.dayOfWeek,
                    startTimeMinutes = rawSlot.startTimeMinutes,
                    endTimeMinutes = rawSlot.endTimeMinutes,
                    roomNumber = rawSlot.room,
                    section = rawSlot.section,
                    batch = rawSlot.batch,
                    instructor = rawSlot.instructor,
                    confidence = rawSlot.confidence,
                    flags = rawSlot.flags,
                    provenance = rawSlot.provenance,
                    isIncluded = rawSlot.componentType != null && rawSlot.confidence != Confidence.RED,
                ),
            )
        }

        // Deduplicate identical pre-merge slots via canonical SlotKey
        val preMergeDistinct = deduplicateBySlotKey(normalizedSlots, subjectByDraftId)

        // Sort chronologically and merge contiguous identical L/T/P cells
        val sortedForMerge = preMergeDistinct.sortedWith(SLOT_SORT_ORDER)
        val mergedSlots = mergeContiguousIdenticalSlots(sortedForMerge, sanitizedDefaultLabUnits)

        // Final canonical dedupe & deterministic sort before live review analysis
        val finalCandidateSlots = deduplicateBySlotKey(mergedSlots, subjectByDraftId)
            .sortedWith(SLOT_SORT_ORDER)

        val baseWarnings = ArrayList<ScanWarning>()
        baseWarnings.addAll(extracted.warnings)
        if (droppedInvalidSlots > 0) {
            baseWarnings.add(
                ScanWarning(
                    message = "Skipped $droppedInvalidSlots invalid class ${if (droppedInvalidSlots == 1) "entry" else "entries"} with missing subject or invalid time range.",
                    severity = Confidence.AMBER,
                ),
            )
        }

        val analysis = ReviewAnalyzer.analyze(
            draftSubjects = subjectDrafts,
            draftSlots = finalCandidateSlots,
            existingSubjects = existingSubjects,
            existingSlots = existingSlots,
            referenceEpochDay = referenceEpochDay,
            baseWarnings = baseWarnings,
        )

        return TimetableImportPlan(
            subjects = subjectDrafts,
            slots = analysis.slots,
            warnings = analysis.warningMessages,
            structuredWarnings = analysis.warnings,
        )
    }

    private fun deduplicateBySlotKey(
        slots: List<ImportedSlotDraft>,
        subjectByDraftId: Map<String, ImportedSubjectDraft>,
    ): List<ImportedSlotDraft> {
        val result = ArrayList<ImportedSlotDraft>(slots.size)
        val seenKeys = HashSet<SlotKey>()
        for (slot in slots) {
            val key = SlotKey.forDraft(slot, subjectByDraftId[slot.subjectDraftId])
            if (seenKeys.add(key)) {
                result.add(slot)
            }
        }
        return result
    }

    private fun mergeContiguousIdenticalSlots(
        sortedSlots: List<ImportedSlotDraft>,
        defaultLabUnits: Int,
    ): List<ImportedSlotDraft> {
        if (sortedSlots.size <= 1) return sortedSlots
        val merged = ArrayList<ImportedSlotDraft>(sortedSlots.size)

        for (candidate in sortedSlots) {
            val matchIndex = merged.indexOfLast { existing ->
                canMergeContiguous(existing, candidate)
            }
            if (matchIndex >= 0) {
                val prev = merged[matchIndex]
                merged[matchIndex] = mergePair(prev, candidate, defaultLabUnits)
            } else {
                merged.add(candidate)
            }
        }
        return merged
    }

    private fun canMergeContiguous(
        earlier: ImportedSlotDraft,
        later: ImportedSlotDraft,
    ): Boolean {
        val earlierType = earlier.componentType ?: return false
        if (earlierType != later.componentType) return false
        if (earlier.subjectDraftId != later.subjectDraftId) return false
        if (earlier.dayOfWeek != later.dayOfWeek) return false
        if (earlier.endTimeMinutes != later.startTimeMinutes) return false
        if (normalizeOptionalToken(earlier.section) != normalizeOptionalToken(later.section)) return false
        if (normalizeOptionalToken(earlier.batch) != normalizeOptionalToken(later.batch)) return false
        if (normalizeOptionalToken(earlier.roomNumber) != normalizeOptionalToken(later.roomNumber)) return false
        if (normalizeOptionalToken(earlier.instructor) != normalizeOptionalToken(later.instructor)) return false
        return true
    }

    private fun mergePair(
        earlier: ImportedSlotDraft,
        later: ImportedSlotDraft,
        defaultLabUnits: Int,
    ): ImportedSlotDraft {
        val combinedFlags = earlier.flags + later.flags
        val worstConfidence = maxConfidenceSeverity(earlier.confidence, later.confidence)
        val explicitUnits = when {
            earlier.hasExplicitUnitsOverride -> earlier.units
            later.hasExplicitUnitsOverride -> later.units
            else -> null
        }
        val mergedUnits = effectiveUnits(
            componentType = earlier.componentType,
            explicitUnits = explicitUnits,
            defaultLabUnits = defaultLabUnits,
        )
        val mergedProvenance = mergeProvenance(earlier.provenance, later.provenance)
        return earlier.copy(
            endTimeMinutes = later.endTimeMinutes,
            units = mergedUnits,
            hasExplicitUnitsOverride = explicitUnits != null,
            instructor = earlier.instructor ?: later.instructor,
            confidence = worstConfidence,
            flags = combinedFlags,
            provenance = mergedProvenance,
        )
    }

    private fun mergeProvenance(first: Provenance?, second: Provenance?): Provenance? {
        if (first == null) return second
        if (second == null) return first
        val refs = listOf(first.cellRef, second.cellRef).filter { it.isNotBlank() }.distinct()
        val texts = listOf(first.rawText, second.rawText).filter { it.isNotBlank() }.distinct()
        val mergedBox = if (first.bbox != null && second.bbox != null && first.page == second.page) {
            first.bbox.copy(
                x0 = minOf(first.bbox.x0, second.bbox.x0),
                y0 = minOf(first.bbox.y0, second.bbox.y0),
                x1 = maxOf(first.bbox.x1, second.bbox.x1),
                y1 = maxOf(first.bbox.y1, second.bbox.y1),
            )
        } else {
            first.bbox ?: second.bbox
        }
        return first.copy(
            cellRef = refs.joinToString("+"),
            bbox = mergedBox,
            rawText = texts.joinToString("\n"),
        )
    }

    private fun maxConfidenceSeverity(a: Confidence, b: Confidence): Confidence = when {
        a == Confidence.RED || b == Confidence.RED -> Confidence.RED
        a == Confidence.AMBER || b == Confidence.AMBER -> Confidence.AMBER
        else -> Confidence.GREEN
    }

    private fun normalizeOptionalToken(raw: String?): String =
        raw.orEmpty().trim().replace(Regex("\\s+"), " ").uppercase()

    fun sanitizeDefaultLabUnits(raw: Int): Int = if (raw == 2) 2 else 1

    fun normalizeCode(raw: String?): String = SlotKey.normalizeCode(raw)

    fun normalizeName(raw: String?): String = SlotKey.normalizeName(raw)

    /**
     * Parses a component type token into [ComponentType], returning `null` for unknown/blank tokens
     * instead of silently coercing them into [ComponentType.LECTURE].
     */
    fun parseComponentTypeOrNull(raw: String): ComponentType? {
        val normalized = raw.trim().uppercase()
        return when (normalized) {
            "L", "LEC", "LECTURE", "LECTURES", "TH", "THEORY" -> ComponentType.LECTURE
            "T", "TUT", "TUTORIAL", "TUTORIALS" -> ComponentType.TUTORIAL
            "P", "PRAC", "PRACTICAL", "PRACTICALS", "LAB", "LABS" -> ComponentType.LAB
            else -> null
        }
    }

    fun parseTimeToMinutes(raw: String, allow2400: Boolean = false): Int? {
        val trimmed = raw.trim()
        TIME_24H_REGEX.matchEntire(trimmed)?.let { match ->
            val hour = match.groupValues[1].toIntOrNull() ?: return null
            val minute = match.groupValues[2].toIntOrNull() ?: return null
            if (minute !in 0..59) return null
            if (hour == 24 && minute == 0 && allow2400) return 1440
            if (hour !in 0..23) return null
            return hour * 60 + minute
        }

        TIME_12H_REGEX.matchEntire(trimmed)?.let { match ->
            val rawHour = match.groupValues[1].toIntOrNull() ?: return null
            val minute = match.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
            val meridiem = match.groupValues[3].uppercase()
            if (rawHour !in 1..12 || minute !in 0..59) return null
            val hour24 = when {
                meridiem == "A" && rawHour == 12 -> 0
                meridiem == "P" && rawHour != 12 -> rawHour + 12
                else -> rawHour
            }
            return hour24 * 60 + minute
        }

        return null
    }

    private fun cleanSingleLine(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ")

    private val SLOT_SORT_ORDER = compareBy<ImportedSlotDraft>(
        { it.dayOfWeek },
        { it.startTimeMinutes },
        { it.endTimeMinutes },
        { it.subjectName },
        { it.componentType?.ordinal ?: Int.MAX_VALUE },
    )
}
