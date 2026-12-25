package io.github.ksvxydv.bunkmath.domain.scan.engine


/**
 * Pure-Kotlin section and batch filter guaranteeing zero sibling-section leaks.
 */
object SectionFilter {

    /**
     * Filters [blocks] to those matching [selectedSection] (case-insensitive) and, when provided,
     * [selectedBatch].
     *
     * - If [selectedSection] is null or blank, returns all [blocks] unchanged.
     * - Blocks with a non-null `section` are included ONLY when `section == selectedSection`.
     * - Batch-only blocks (`section == null && batch != null`) are included only when
     *   [selectedBatch] matches `batch` (so filtering for `CSA` or `ECA` never leaks sibling
     *   sections or unselected sub-batches).
     * - Unsectioned common blocks (`section == null && batch == null`) are included only when
     *   the chart itself is single-section or no sibling sections exist.
     */
    fun filter(
        blocks: List<PositionedBlock>,
        selectedSection: String?,
        selectedBatch: String? = null,
        isSingleSectionChart: Boolean = false,
    ): List<PositionedBlock> {
        val targetSection = selectedSection?.trim()?.uppercase()?.ifEmpty { null }
            ?: return blocks
        val targetBatch = selectedBatch?.trim()?.uppercase()?.ifEmpty { null }

        return blocks.filter { positioned ->
            val blockSection = positioned.block.section?.trim()?.uppercase()?.ifEmpty { null }
            val blockBatch = positioned.block.batch?.trim()?.uppercase()?.ifEmpty { null }

            when {
                blockSection != null -> blockSection == targetSection &&
                    (targetBatch == null || blockBatch == null || blockBatch == targetBatch)
                blockBatch != null -> targetBatch != null && blockBatch == targetBatch
                else -> isSingleSectionChart
            }
        }
    }
}
