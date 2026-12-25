package io.github.ksvxydv.bunkmath.domain.scan

import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Pure-Kotlin exporter for anonymized Timetable Scanner diagnostics.
 *
 * Emits ONLY geometry metrics, row/column counts, lunch detection, confidence counts
 * (`GREEN`/`AMBER`/`RED`), and warning enum flags. By construction, this exporter never reads
 * subject names, subject codes, instructor names, room strings, section/chart titles, header
 * text, or free-form warning messages.
 */
object ScanDiagnosticExporter {

    const val SCHEMA_VERSION = 1

    fun exportJson(
        columns: List<ColumnModel>,
        slots: List<ImportedSlotDraft>,
        subjectCount: Int,
        structuredWarnings: List<ScanWarning>,
        headerWarnings: List<ScanWarning>,
        isOfflinePdf: Boolean,
        hasHeaderGapWarning: Boolean,
    ): String {
        val slotColumnCount = columns.count { it.kind == ColumnKind.SLOT }
        val lunchIndices = columns.filter { it.kind == ColumnKind.LUNCH }.map { it.index }.sorted()
        val detectedDays = slots.map { it.dayOfWeek }.filter { it in 1..7 }.distinct().sorted()

        val greenCount = slots.count { it.confidence == Confidence.GREEN }
        val amberCount = slots.count { it.confidence == Confidence.AMBER }
        val redCount = slots.count { it.confidence == Confidence.RED }

        val lectureCount = slots.count { it.componentType == ComponentType.LECTURE }
        val tutorialCount = slots.count { it.componentType == ComponentType.TUTORIAL }
        val labCount = slots.count { it.componentType == ComponentType.LAB }
        val unknownTypeCount = slots.count { it.componentType == null }

        val byDay = (1..7).associateWith { day -> slots.count { it.dayOfWeek == day } }
            .filterValues { it > 0 }

        val warningFlags = buildSet {
            structuredWarnings.forEach { it.flag?.name?.let(::add) }
            headerWarnings.forEach { it.flag?.name?.let(::add) }
            columns.forEach { col -> col.warnings.forEach { it.flag?.name?.let(::add) } }
        }.sorted()

        val slotFlagCounts = slots
            .flatMap { it.flags }
            .groupingBy { it.name }
            .eachCount()
            .entries
            .sortedBy { it.key }
            .associate { it.key to it.value }

        val sb = StringBuilder(1024)
        sb.append("{\n")
        sb.append("  \"schemaVersion\": ").append(SCHEMA_VERSION).append(",\n")
        sb.append("  \"redacted\": true,\n")
        sb.append("  \"sourceMode\": \"").append(if (isOfflinePdf) "offline_pdf" else "image_or_other").append("\",\n")

        // Geometry
        sb.append("  \"geometry\": {\n")
        sb.append("    \"columnCount\": ").append(columns.size).append(",\n")
        sb.append("    \"slotColumnCount\": ").append(slotColumnCount).append(",\n")
        sb.append("    \"lunchDetected\": ").append(lunchIndices.isNotEmpty()).append(",\n")
        sb.append("    \"lunchColumnIndices\": ").append(intListJson(lunchIndices)).append(",\n")
        sb.append("    \"detectedDayCount\": ").append(detectedDays.size).append(",\n")
        sb.append("    \"detectedDays\": ").append(intListJson(detectedDays)).append(",\n")
        sb.append("    \"columns\": [\n")
        columns.sortedBy { it.index }.forEachIndexed { idx, col ->
            val colFlags = col.warnings.mapNotNull { it.flag?.name }.distinct().sorted()
            sb.append("      {\n")
            sb.append("        \"index\": ").append(col.index).append(",\n")
            sb.append("        \"kind\": \"").append(col.kind.name).append("\",\n")
            sb.append("        \"startTimeMinutes\": ").append(col.startTimeMinutes ?: "null").append(",\n")
            sb.append("        \"endTimeMinutes\": ").append(col.endTimeMinutes ?: "null").append(",\n")
            sb.append("        \"x0\": ").append(formatDouble(col.x0)).append(",\n")
            sb.append("        \"x1\": ").append(formatDouble(col.x1)).append(",\n")
            sb.append("        \"warningFlags\": ").append(stringListJson(colFlags)).append("\n")
            sb.append("      }").append(if (idx < columns.lastIndex) "," else "").append("\n")
        }
        sb.append("    ]\n")
        sb.append("  },\n")

        // Confidence & counts
        sb.append("  \"confidenceCounts\": {\n")
        sb.append("    \"GREEN\": ").append(greenCount).append(",\n")
        sb.append("    \"AMBER\": ").append(amberCount).append(",\n")
        sb.append("    \"RED\": ").append(redCount).append("\n")
        sb.append("  },\n")

        sb.append("  \"slots\": {\n")
        sb.append("    \"totalCount\": ").append(slots.size).append(",\n")
        sb.append("    \"includedCount\": ").append(slots.count { it.isIncluded }).append(",\n")
        sb.append("    \"multiUnitCount\": ").append(slots.count { it.units > 1 }).append(",\n")
        sb.append("    \"byComponent\": {\n")
        sb.append("      \"LECTURE\": ").append(lectureCount).append(",\n")
        sb.append("      \"TUTORIAL\": ").append(tutorialCount).append(",\n")
        sb.append("      \"LAB\": ").append(labCount).append(",\n")
        sb.append("      \"UNKNOWN\": ").append(unknownTypeCount).append("\n")
        sb.append("    },\n")
        sb.append("    \"byDay\": ").append(intMapJson(byDay)).append("\n")
        sb.append("  },\n")

        sb.append("  \"subjects\": {\n")
        sb.append("    \"totalCount\": ").append(subjectCount).append("\n")
        sb.append("  },\n")

        sb.append("  \"flags\": {\n")
        sb.append("    \"hasHeaderGapWarning\": ").append(hasHeaderGapWarning).append(",\n")
        sb.append("    \"warningFlags\": ").append(stringListJson(warningFlags)).append(",\n")
        sb.append("    \"slotFlagCounts\": ").append(stringIntMapJson(slotFlagCounts)).append("\n")
        sb.append("  }\n")
        sb.append("}\n")
        return sb.toString()
    }

    private fun formatDouble(value: Double): String {
        if (!value.isFinite()) return "0.00"
        val scaled = (value * 100.0).roundToLong()
        if (scaled == 0L) return "0.00"
        val sign = if (scaled < 0L) "-" else ""
        val magnitude = abs(scaled)
        val whole = magnitude / 100L
        val frac = (magnitude % 100L).toString().padStart(2, '0')
        return "$sign$whole.$frac"
    }

    private fun intListJson(values: List<Int>): String =
        values.joinToString(prefix = "[", postfix = "]", separator = ", ")

    private fun stringListJson(values: List<String>): String =
        values.joinToString(prefix = "[", postfix = "]", separator = ", ") { "\"${escapeJson(it)}\"" }

    private fun intMapJson(map: Map<Int, Int>): String =
        map.entries.joinToString(prefix = "{", postfix = "}", separator = ", ") { (k, v) ->
            "\"$k\": $v"
        }

    private fun stringIntMapJson(map: Map<String, Int>): String =
        map.entries.joinToString(prefix = "{", postfix = "}", separator = ", ") { (k, v) ->
            "\"${escapeJson(k)}\": $v"
        }

    private fun escapeJson(raw: String): String = buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }
}
