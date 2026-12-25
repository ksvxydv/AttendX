package io.github.ksvxydv.bunkmath.scan

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ExpectedChart(
    val chart: String,
    @SerialName("pdf_pages") val pdfPages: List<Int>,
    val columns: List<ColumnSpec>,
    @SerialName("header_warnings") val headerWarnings: List<String> = emptyList(),
    val faculty: Map<String, String> = emptyMap(),
    val legend: Map<String, LegendEntry> = emptyMap(),
    @SerialName("hours_invariant_mismatches") val hoursInvariantMismatches: List<String> = emptyList(),
    val slots: List<FixtureSlot>,
)

@Serializable
data class ColumnSpec(
    val index: Int,
    val kind: String,
    val start: String,
    val end: String,
    val x0: Double,
    val x1: Double,
    @SerialName("header_text") val headerText: String,
)

@Serializable
data class LegendEntry(
    val name: String? = null,
    val hours: Map<String, Int> = emptyMap(),
    @SerialName("instructor_by_section") val instructorBySection: Map<String, String> = emptyMap(),
)

@Serializable
data class FixtureSlot(
    val day: String,
    val start: String,
    val end: String,
    val course: String,
    val type: String,
    val section: String? = null,
    val batch: String? = null,
    val room: String? = null,
    val instructor: String? = null,
    @SerialName("raw_tail") val rawTail: String? = null,
    @SerialName("cell_ref") val cellRef: String,
    val flags: List<String> = emptyList(),
    val confidence: String,
) {
    /** Canonical structural key used for slot-F1 matching. */
    fun structuralKey(): SlotKey = SlotKey(
        day = day.lowercase(),
        start = start,
        end = end,
        course = course.uppercase(),
        type = type.uppercase(),
        section = section?.uppercase(),
        batch = batch?.uppercase(),
    )

    /** Strict equality key used to verify a GREEN slot is truly error-free. */
    fun strictKey(): StrictSlotKey = StrictSlotKey(
        structural = structuralKey(),
        room = room?.trim()?.uppercase(),
        instructor = instructor?.trim()?.uppercase(),
    )
}

data class SlotKey(
    val day: String,
    val start: String,
    val end: String,
    val course: String,
    val type: String,
    val section: String?,
    val batch: String?,
)

data class StrictSlotKey(
    val structural: SlotKey,
    val room: String?,
    val instructor: String?,
)

@Serializable
data class KnownDefectsFile(
    val description: String = "",
    @SerialName("hours_mismatches") val hoursMismatches: List<KnownHoursMismatch> = emptyList(),
    @SerialName("header_defects") val headerDefects: List<KnownHeaderDefect> = emptyList(),
    @SerialName("formatting_quirks") val formattingQuirks: List<KnownFormattingQuirk> = emptyList(),
)

@Serializable
data class KnownHoursMismatch(
    val chart: String,
    val section: String? = null,
    val course: String,
    val type: String,
    @SerialName("cell_ref") val cellRef: String,
    @SerialName("counted_hours") val countedHours: Int,
    @SerialName("legend_hours") val legendHours: Int,
    val reason: String,
    @SerialName("expected_confidence") val expectedConfidence: String = "AMBER",
)

@Serializable
data class KnownHeaderDefect(
    val chart: String,
    val column: String,
    @SerialName("printed_header") val printedHeader: String,
    @SerialName("resolved_time") val resolvedTime: String,
    val reason: String,
)

@Serializable
data class KnownFormattingQuirk(
    val chart: String? = null,
    val token: String,
    val kind: String,
    val detail: String,
    @SerialName("expected_confidence") val expectedConfidence: String = "AMBER",
)

@Serializable
data class PageGeometry(
    val page: Int,
    val width: Double,
    val height: Double,
    val words: List<GeometryWord>,
    val segments: List<GeometrySegment>,
)

@Serializable
data class GeometryWord(
    val text: String,
    val x0: Double,
    val y0: Double,
    val x1: Double,
    val y1: Double,
)

@Serializable
data class GeometrySegment(
    val x0: Double,
    val y0: Double,
    val x1: Double,
    val y1: Double,
)

data class ScorecardResult(
    val chart: String,
    val expectedCount: Int,
    val predictedCount: Int,
    val truePositives: Int,
    val falsePositives: Int,
    val falseNegatives: Int,
    val precision: Double,
    val recall: Double,
    val slotF1: Double,
    val driftCount: Int,
    val leakCount: Int,
    val silentWrongCount: Int,
)

object Scorecard {

    fun evaluate(
        chart: String,
        expected: List<FixtureSlot>,
        predicted: List<FixtureSlot>,
        allowedSections: Set<String>? = null,
    ): ScorecardResult {
        val expectedCounts = expected.groupingBy { it.structuralKey() }.eachCount().toMutableMap()
        val predictedCounts = predicted.groupingBy { it.structuralKey() }.eachCount()

        var tp = 0
        for ((key, predN) in predictedCounts) {
            val expN = expectedCounts[key] ?: 0
            val matched = minOf(predN, expN)
            tp += matched
            expectedCounts[key] = expN - matched
        }
        val fp = predicted.size - tp
        val fn = expected.size - tp

        val precision = if (predicted.isEmpty()) 1.0 else tp.toDouble() / predicted.size.toDouble()
        val recall = if (expected.isEmpty()) 1.0 else tp.toDouble() / expected.size.toDouble()
        val f1 = if (precision + recall == 0.0) 0.0 else (2.0 * precision * recall) / (precision + recall)

        val expectedStrictPool = expected.groupingBy { it.strictKey() }.eachCount().toMutableMap()
        var silentWrong = 0
        for (slot in predicted) {
            val sk = slot.strictKey()
            val remaining = expectedStrictPool[sk] ?: 0
            if (remaining > 0) {
                expectedStrictPool[sk] = remaining - 1
            } else if (slot.confidence.equals("GREEN", ignoreCase = true)) {
                silentWrong++
            }
        }

        // Unmatched predicted slots whose (day, course, type, section, batch) exists
        // in expected at a different time slot indicate column drift.
        val unmatchedExpected = expectedCounts.filterValues { it > 0 }.keys
        val expectedIdentityByDay = unmatchedExpected.map {
            DriftKey(it.day, it.course, it.type, it.section, it.batch)
        }.toSet()
        val expectedMatchedPool = expected.groupingBy { it.structuralKey() }.eachCount().toMutableMap()
        var drift = 0
        for (slot in predicted) {
            val key = slot.structuralKey()
            val rem = expectedMatchedPool[key] ?: 0
            if (rem > 0) {
                expectedMatchedPool[key] = rem - 1
            } else {
                val dk = DriftKey(key.day, key.course, key.type, key.section, key.batch)
                if (dk in expectedIdentityByDay) {
                    drift++
                }
            }
        }

        val validSections = allowedSections
            ?: expected.mapNotNull { it.section?.uppercase() }.toSet()
        val leak = if (validSections.isEmpty()) {
            0
        } else {
            predicted.count { slot ->
                val sec = slot.section?.uppercase()
                sec != null && sec !in validSections
            }
        }

        return ScorecardResult(
            chart = chart,
            expectedCount = expected.size,
            predictedCount = predicted.size,
            truePositives = tp,
            falsePositives = fp,
            falseNegatives = fn,
            precision = precision,
            recall = recall,
            slotF1 = f1,
            driftCount = drift,
            leakCount = leak,
            silentWrongCount = silentWrong,
        )
    }

    private data class DriftKey(
        val day: String,
        val course: String,
        val type: String,
        val section: String?,
        val batch: String?,
    )
}
