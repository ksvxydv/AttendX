package io.github.ksvxydv.bunkmath.domain.scan

/**
 * Pure-Kotlin room label sanitizer stripping leading `"Room:"`, `"Room "`, `"Rm:"`, `"Rm."`,
 * and `"Rm "` prefixes while normalizing whitespace.
 */
object RoomNameSanitizer {

    private val LEADING_ROOM_PREFIX_REGEX = Regex(
        """^(?:(?:room|rm)(?:\s*[:.]\s*|\s+))+""",
        RegexOption.IGNORE_CASE,
    )
    private val BARE_ROOM_PREFIX_REGEX = Regex(
        """^(?:room|rm)\s*[:.]?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val LEADING_INSTRUCTOR_PREFIX_REGEX = Regex(
        """^(?:prof|professor|faculty|instructor)(?:\s*[:.]\s*|\s+)""",
        RegexOption.IGNORE_CASE,
    )
    private val BARE_INSTRUCTOR_PREFIX_REGEX = Regex(
        """^(?:prof|professor|faculty|instructor)\s*[:.]?\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val WHITESPACE_REGEX = Regex("""\s+""")

    fun sanitize(raw: String?): String? {
        val collapsed = raw?.trim()?.replace(WHITESPACE_REGEX, " ")?.ifEmpty { null } ?: return null
        if (BARE_ROOM_PREFIX_REGEX.matches(collapsed)) return null
        val stripped = collapsed.replace(LEADING_ROOM_PREFIX_REGEX, "").trim()
        return stripped.ifEmpty { null }
    }

    /**
     * Strips leading cell-level `"Prof."`, `"Prof:"`, `"Prof "`, `"Faculty:"`, or `"Instructor:"`
     * prefixes while preserving `"Dr."` and full academic names resolved from a faculty legend.
     */
    fun sanitizeInstructorCellPrefix(raw: String?): String? {
        val collapsed = raw?.trim()?.replace(WHITESPACE_REGEX, " ")?.ifEmpty { null } ?: return null
        if (BARE_INSTRUCTOR_PREFIX_REGEX.matches(collapsed)) return null
        val stripped = collapsed.replace(LEADING_INSTRUCTOR_PREFIX_REGEX, "").trim()
        return stripped.ifEmpty { null }
    }
}
