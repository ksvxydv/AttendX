package io.github.ksvxydv.bunkmath.domain.scan

import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanDiagnosticExporterTest {

    @Test
    fun exportJson_containsGeometryConfidenceAndFlags_andRedactsAllPiiStrings() {
        val secretSubject = "Quantum Cryptography SECRET_SUB"
        val secretTeacher = "Prof. Alice SECRET_PROF"
        val secretRoom = "LH-404 SECRET_ROOM"
        val secretHeader = "09:00-10:00 SECRET_HDR"
        val secretWarningMsg = "Mismatch in $secretSubject with $secretTeacher at $secretRoom"
        val secretSection = "CSE-A SECRET_SEC"
        val secretBatch = "B2 SECRET_BATCH"

        val columns = listOf(
            ColumnModel(
                index = 0,
                kind = ColumnKind.SLOT,
                startTime = "09:00",
                endTime = "10:00",
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                x0 = 100.0,
                x1 = 180.0,
                headerText = secretHeader,
                warnings = listOf(ScanWarning(ScanFlag.HEADER_GAP, secretWarningMsg)),
            ),
            ColumnModel(
                index = 1,
                kind = ColumnKind.LUNCH,
                startTime = "12:00",
                endTime = "13:00",
                startTimeMinutes = 720,
                endTimeMinutes = 780,
                x0 = 180.0,
                x1 = 220.0,
                headerText = "LUNCH SECRET_LUNCH",
            ),
        )

        val slots = listOf(
            ImportedSlotDraft(
                draftId = "d1",
                subjectDraftId = "sub1",
                subjectName = secretSubject,
                componentType = ComponentType.LECTURE,
                units = 1,
                dayOfWeek = 1,
                startTimeMinutes = 540,
                endTimeMinutes = 600,
                roomNumber = secretRoom,
                section = secretSection,
                batch = secretBatch,
                instructor = secretTeacher,
                confidence = Confidence.GREEN,
                flags = emptySet(),
            ),
            ImportedSlotDraft(
                draftId = "d2",
                subjectDraftId = "sub1",
                subjectName = secretSubject,
                componentType = ComponentType.LAB,
                units = 2,
                dayOfWeek = 3,
                startTimeMinutes = 840,
                endTimeMinutes = 960,
                roomNumber = secretRoom,
                section = secretSection,
                batch = secretBatch,
                instructor = secretTeacher,
                confidence = Confidence.AMBER,
                flags = setOf(ScanFlag.FUSED_TOKEN),
                warningMessage = secretWarningMsg,
            ),
            ImportedSlotDraft(
                draftId = "d3",
                subjectDraftId = "sub1",
                subjectName = secretSubject,
                componentType = null,
                units = 1,
                dayOfWeek = 3,
                startTimeMinutes = 600,
                endTimeMinutes = 660,
                roomNumber = secretRoom,
                instructor = secretTeacher,
                confidence = Confidence.RED,
                flags = setOf(ScanFlag.UNKNOWN_COMPONENT_TYPE),
                warningMessage = secretWarningMsg,
            ),
        )

        val json = ScanDiagnosticExporter.exportJson(
            columns = columns,
            slots = slots,
            subjectCount = 1,
            structuredWarnings = listOf(ScanWarning(ScanFlag.HOURS_MISMATCH, secretWarningMsg)),
            headerWarnings = listOf(ScanWarning(ScanFlag.HEADER_GAP, secretWarningMsg)),
            isOfflinePdf = true,
            hasHeaderGapWarning = true,
        )

        // Contains expected anonymized structure & counts
        assertTrue(json.contains("\"redacted\": true"))
        assertTrue(json.contains("\"sourceMode\": \"offline_pdf\""))
        assertTrue(json.contains("\"columnCount\": 2"))
        assertTrue(json.contains("\"slotColumnCount\": 1"))
        assertTrue(json.contains("\"lunchDetected\": true"))
        assertTrue(json.contains("\"lunchColumnIndices\": [1]"))
        assertTrue(json.contains("\"detectedDayCount\": 2"))
        assertTrue(json.contains("\"GREEN\": 1"))
        assertTrue(json.contains("\"AMBER\": 1"))
        assertTrue(json.contains("\"RED\": 1"))
        assertTrue(json.contains("\"LECTURE\": 1"))
        assertTrue(json.contains("\"LAB\": 1"))
        assertTrue(json.contains("\"UNKNOWN\": 1"))
        assertTrue(json.contains("\"HEADER_GAP\""))
        assertTrue(json.contains("\"HOURS_MISMATCH\""))
        assertTrue(json.contains("\"FUSED_TOKEN\": 1"))
        assertTrue(json.contains("\"UNKNOWN_COMPONENT_TYPE\": 1"))

        // Strictly zero PII / raw text leakage
        assertFalse(json.contains("SECRET_SUB"))
        assertFalse(json.contains("SECRET_PROF"))
        assertFalse(json.contains("SECRET_ROOM"))
        assertFalse(json.contains("SECRET_HDR"))
        assertFalse(json.contains("SECRET_LUNCH"))
        assertFalse(json.contains("SECRET_SEC"))
        assertFalse(json.contains("SECRET_BATCH"))
        assertFalse(json.contains("Quantum Cryptography"))
        assertFalse(json.contains("Prof. Alice"))
        assertFalse(json.contains("LH-404"))
    }
}
