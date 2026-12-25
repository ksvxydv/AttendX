package io.github.ksvxydv.bunkmath.domain.scan

/**
 * Extraction and validation confidence tier for scanned timetable blocks and slots.
 *
 * - [GREEN]: Clean deterministic parse that passed all structural and legend invariants.
 * - [AMBER]: Parsed with minor ambiguity or heuristic recovery (e.g., fused token, fuzzy faculty).
 * - [RED]: Unresolved conflict or unknown type; excluded by default until user reviews.
 */
enum class Confidence {
    GREEN,
    AMBER,
    RED,
}

/** Structured diagnostic flags attached to headers, parsed blocks, slots, and scan results. */
enum class ScanFlag {
    UNKNOWN_COMPONENT_TYPE,
    HEADER_GAP,
    HEADER_TIME_ANOMALY,
    FUSED_TOKEN,
    FUZZY_INSTRUCTOR,
    PAGE_BREAK_PAIRED,
    PAGE_BREAK_PAIRED_FIFO,
    PAGE_BREAK_ORPHAN_TAIL,
    TAIL_SPILLED_TO_NEXT_PAGE,
    FROM_CONTINUATION_PAGE,
    STRAY_OPEN_PAREN,
    EXTRA_CLOSE_PAREN,
    PUNCTUATION_TAIL,
    BATCH_LAB_NO_SECTION,
    LEGEND_MISMATCH,
    HOURS_MISMATCH,
    SECTION_MISSING,
    INSTRUCTOR_INFERRED_NO_LEGEND_KEY,
    NO_RULING_LINES_FALLBACK,
    OCR_DEGRADED,
    DEGRADED_MODEL,
    DUPLICATE_OF_EXISTING,
    DUPLICATE_IN_DRAFT,
    TIME_OVERLAP,
    AI_VISION_PARSED,
}

/** Structured warning surfaced from scanning, mapping, or live review analysis. */
data class ScanWarning(
    val flag: ScanFlag? = null,
    val message: String,
    val severity: Confidence = Confidence.AMBER,
    val cellRef: String? = null,
)
