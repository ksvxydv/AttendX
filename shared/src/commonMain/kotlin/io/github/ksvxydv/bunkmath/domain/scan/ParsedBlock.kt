package io.github.ksvxydv.bunkmath.domain.scan

import io.github.ksvxydv.bunkmath.domain.model.ComponentType

/**
 * Single parsed class block extracted from a timetable cell.
 *
 * [componentType] is intentionally nullable so unknown component markers (e.g. `"X"`, `""`, `"S"`)
 * are never silently coerced into [ComponentType.LECTURE] and instead surface [ScanFlag.UNKNOWN_COMPONENT_TYPE].
 */
data class ParsedBlock(
    val courseCode: String,
    val courseName: String? = null,
    val componentType: ComponentType?,
    val rawComponentType: String? = null,
    val section: String? = null,
    val batch: String? = null,
    val room: String? = null,
    val instructor: String? = null,
    val flags: Set<ScanFlag> = emptySet(),
    val confidence: Confidence = if (componentType == null) Confidence.RED else Confidence.GREEN,
    val provenance: Provenance? = null,
)
