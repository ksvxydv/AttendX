package io.github.ksvxydv.bunkmath.domain.scan

import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot

/**
 * Single canonical identity key for a weekly timetable slot shared across [TimetableImportMapper],
 * [ReviewAnalyzer], and [io.github.ksvxydv.bunkmath.data.repository.AttendanceRepository]
 * transaction-level deduplication.
 *
 * Normalization rules:
 * - [subjectKey]:
 *   - For any persisted [TimetableSlot] or matched existing subject (`SubjectMatchStatus.MatchedExisting`):
 *     `"id:<trimmedSubjectId>"`.
 *   - For an unsaved draft subject (`SubjectMatchStatus.NewSubject`):
 *     `"code:<UPPERCASE_ALPHANUMERIC_CODE>"` when `code` contains at least one alphanumeric char;
 *     otherwise `"name:<lowercase_single_spaced_name>"` when `name` is non-blank;
 *     otherwise `"draft:<trimmedDraftId>"`.
 *   - Inside a Room import transaction, once every included subject resolves to a persisted
 *     `subjectId` (matched or newly inserted), all keys use `"id:<resolvedSubjectId>"` so draft
 *     slots and existing DB slots share one exact key space.
 * - [dayOfWeek]: ISO day-of-week `1..7` (Monday = 1 .. Sunday = 7).
 * - [startMinutes]: Minutes since midnight (`0..1439`).
 * - [endMinutes]: Minutes since midnight (`1..1440`).
 * - [componentType]: [ComponentType] enum value, or `null` when unresolved (`UNKNOWN_COMPONENT_TYPE`).
 */
data class SlotKey(
    val subjectKey: String,
    val dayOfWeek: Int,
    val startMinutes: Int,
    val endMinutes: Int,
    val componentType: ComponentType?,
) {
    companion object {
        private val NON_ALNUM_REGEX = Regex("[^A-Z0-9]")
        private val MULTI_SPACE_REGEX = Regex("\\s+")

        /** Uppercase alphanumeric normalization for course codes (`"cs-301 "` -> `"CS301"`). */
        fun normalizeCode(raw: String?): String =
            raw.orEmpty().uppercase().replace(NON_ALNUM_REGEX, "")

        /** Lowercase single-space normalization for subject names. */
        fun normalizeName(raw: String?): String =
            raw.orEmpty().trim().replace(MULTI_SPACE_REGEX, " ").lowercase()

        /** Canonical subject key for a persisted subject ID. */
        fun subjectIdKey(subjectId: String): String = "id:${subjectId.trim()}"

        /** Canonical subject key for an [ImportedSubjectDraft]. */
        fun subjectDraftKey(subject: ImportedSubjectDraft): String = when (val status = subject.matchStatus) {
            is SubjectMatchStatus.MatchedExisting -> subjectIdKey(status.existingId)
            SubjectMatchStatus.NewSubject -> {
                val normCode = normalizeCode(subject.code)
                if (normCode.isNotEmpty()) {
                    "code:$normCode"
                } else {
                    val normName = normalizeName(subject.name)
                    if (normName.isNotEmpty()) {
                        "name:$normName"
                    } else {
                        "draft:${subject.draftId.trim()}"
                    }
                }
            }
        }

        /** Canonical [SlotKey] for a persisted [TimetableSlot] in Room. */
        fun forExisting(slot: TimetableSlot): SlotKey = SlotKey(
            subjectKey = subjectIdKey(slot.subjectId),
            dayOfWeek = slot.dayOfWeek,
            startMinutes = slot.startTimeMinutes,
            endMinutes = slot.endTimeMinutes,
            componentType = slot.componentType,
        )

        /** Canonical [SlotKey] for an [ImportedSlotDraft] paired with its owning [ImportedSubjectDraft]. */
        fun forDraft(
            slot: ImportedSlotDraft,
            subject: ImportedSubjectDraft?,
        ): SlotKey = SlotKey(
            subjectKey = subject?.let(::subjectDraftKey) ?: "draft:${slot.subjectDraftId.trim()}",
            dayOfWeek = slot.dayOfWeek,
            startMinutes = slot.startTimeMinutes,
            endMinutes = slot.endTimeMinutes,
            componentType = slot.componentType,
        )

        /** Canonical [SlotKey] for a slot resolved to a persisted `subjectId` inside a DB transaction. */
        fun forPersistedSubject(
            subjectId: String,
            dayOfWeek: Int,
            startMinutes: Int,
            endMinutes: Int,
            componentType: ComponentType?,
        ): SlotKey = SlotKey(
            subjectKey = subjectIdKey(subjectId),
            dayOfWeek = dayOfWeek,
            startMinutes = startMinutes,
            endMinutes = endMinutes,
            componentType = componentType,
        )
    }
}
