package io.github.ksvxydv.bunkmath.data.scan.remote

import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.scan.CellRepairInput
import io.github.ksvxydv.bunkmath.domain.scan.CropTranscribeInput
import io.github.ksvxydv.bunkmath.domain.scan.QuotaScope
import io.github.ksvxydv.bunkmath.domain.scan.RepairOutcome
import io.github.ksvxydv.bunkmath.domain.scan.ScannerError
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract verification parsing the shared Worker v2 JSON samples under
 * `app/src/test/resources/fixtures/contract/` and verifying header/PDF/BYOK guardrails.
 */
class ScannerClientContractTest {

    private fun readFixture(name: String): String {
        val stream = checkNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/contract/$name")) {
            "Missing contract fixture: $name"
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun clientWith(
        byokKey: String? = null,
        appToken: String = "",
        interceptor: Interceptor,
    ): OkHttpScannerClient {
        val http = OkHttpClient.Builder().addInterceptor(interceptor).build()
        return OkHttpScannerClient(
            okHttpClient = http,
            byokKeyStore = InMemoryByokKeyStore(byokKey),
            installId = "inst_contract_01",
            workerBaseUrl = "https://worker.test/",
            geminiBaseUrl = "https://gemini.test/v1beta",
            appToken = appToken,
        )
    }

    private fun jsonResponse(chain: Interceptor.Chain, code: Int, body: String): Response =
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("HTTP $code")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    @Test
    fun parseSuccessRepairCells_fixtureMatchesContractAndRequestsSchemaV2() = runTest {
        var capturedBody = ""
        var capturedInstallId = ""
        var capturedClient = ""
        val client = clientWith { chain ->
            val buf = Buffer()
            chain.request().body?.writeTo(buf)
            capturedBody = buf.readUtf8()
            capturedInstallId = chain.request().header(OkHttpScannerClient.HEADER_INSTALL_ID).orEmpty()
            capturedClient = chain.request().header(OkHttpScannerClient.HEADER_CLIENT).orEmpty()
            jsonResponse(chain, 200, readFixture("success_repair_cells.json"))
        }

        val outcome = client.repairCells(
            listOf(CellRepairInput(cellRef = "Mon/col2", rawText = "CSN13400(L) CSA CSNB2, IND")),
        )

        assertTrue(outcome is RepairOutcome.Success)
        outcome as RepairOutcome.Success
        assertEquals(2, outcome.meta.schemaVersion)
        assertEquals("gemini-3.8-flash", outcome.meta.model)
        assertFalse(outcome.meta.degraded)
        assertFalse(outcome.meta.cached)
        assertEquals(1, outcome.results.size)
        val slot = outcome.results.single().slots.single()
        assertEquals("CSN13400", slot.subjectCode)
        assertEquals(ComponentType.LECTURE, slot.componentType)
        assertEquals("CSNB2", slot.room)
        assertTrue(capturedBody.contains("\"schemaVersion\":2"))
        assertTrue(capturedBody.contains("\"mode\":\"repair-cells\""))
        assertEquals("inst_contract_01", capturedInstallId)
        assertEquals("bunkmath-android", capturedClient)
    }

    @Test
    fun parseSuccessTranscribeCrops_fixtureReportsCachedTrue() = runTest {
        val client = clientWith { chain ->
            jsonResponse(chain, 200, readFixture("success_transcribe_crops.json"))
        }
        val outcome = client.transcribeCrops(
            listOf(CropTranscribeInput(cellRef = "Wed/col4", mimeType = "image/png", base64Data = "iVBORw0KGgo=")),
        )
        assertTrue(outcome is RepairOutcome.Success)
        outcome as RepairOutcome.Success
        assertTrue(outcome.meta.cached)
        assertFalse(outcome.meta.degraded)
        assertEquals(ComponentType.LAB, outcome.results.single().slots.single().componentType)
    }

    @Test
    fun parseDegradedFlashLite_fixtureSetsDegradedTrue() = runTest {
        val client = clientWith { chain ->
            jsonResponse(chain, 200, readFixture("degraded_flash_lite.json"))
        }
        val outcome = client.repairCells(listOf(CellRepairInput("Tue/col3", "CSN13201(T) CSA C204")))
        assertTrue(outcome is RepairOutcome.Success)
        outcome as RepairOutcome.Success
        assertTrue(outcome.meta.degraded)
        assertEquals("gemini-3.5-flash-lite", outcome.meta.model)
        assertEquals(ComponentType.TUTORIAL, outcome.results.single().slots.single().componentType)
    }

    @Test
    fun parseErrorFixtures_dayQuotaMinuteQuotaBusyRateLimitedAndInvalid() = runTest {
        val dayClient = clientWith { jsonResponse(it, 429, readFixture("error_quota_day.json")) }
        val dayOutcome = dayClient.repairCells(listOf(CellRepairInput("Mon/col1", "abc"))) as RepairOutcome.Failure
        assertTrue(dayOutcome.error is ScannerError.QuotaExceeded)
        val dayErr = dayOutcome.error as ScannerError.QuotaExceeded
        assertEquals(QuotaScope.DAY, dayErr.scope)
        assertEquals(ScannerError.DAILY_QUOTA_MESSAGE, dayErr.userMessage())
        assertFalse(dayErr.userMessage().contains("wait a minute", ignoreCase = true))

        val minClient = clientWith { jsonResponse(it, 429, readFixture("error_quota_minute.json")) }
        val minOutcome = minClient.repairCells(listOf(CellRepairInput("Mon/col1", "abc"))) as RepairOutcome.Failure
        val minErr = minOutcome.error as ScannerError.QuotaExceeded
        assertEquals(QuotaScope.MINUTE, minErr.scope)
        assertEquals(35, minErr.retryAfterSec)
        assertTrue(minErr.userMessage().contains("35s"))

        val busyClient = clientWith { jsonResponse(it, 503, readFixture("error_busy_503.json")) }
        val busyOutcome = busyClient.repairCells(listOf(CellRepairInput("Mon/col1", "abc"))) as RepairOutcome.Failure
        val busyErr = busyOutcome.error as ScannerError.ServiceBusy
        assertEquals(15, busyErr.retryAfterSec)

        val rlClient = clientWith { jsonResponse(it, 429, readFixture("error_rate_limited.json")) }
        val rlOutcome = rlClient.repairCells(listOf(CellRepairInput("Mon/col1", "abc"))) as RepairOutcome.Failure
        val rlErr = rlOutcome.error as ScannerError.RateLimited
        assertEquals(60, rlErr.retryAfterSec)

        val invClient = clientWith { jsonResponse(it, 400, readFixture("error_invalid_pdf.json")) }
        val invOutcome = invClient.repairCells(listOf(CellRepairInput("Mon/col1", "abc"))) as RepairOutcome.Failure
        assertTrue(invOutcome.error is ScannerError.InvalidRequest)
    }

    @Test
    fun transcribeCrops_rejectsPdfMimeAndPdfMagicBytesBeforeAnyNetworkCall() = runTest {
        var networkCalls = 0
        val client = clientWith { chain ->
            networkCalls++
            jsonResponse(chain, 200, readFixture("success_transcribe_crops.json"))
        }

        val mimePdf = client.transcribeCrops(
            listOf(CropTranscribeInput("Mon/col1", "application/pdf", "iVBORw0KGgo=")),
        ) as RepairOutcome.Failure
        assertTrue(mimePdf.error is ScannerError.InvalidRequest)

        val magicPdf = client.transcribeCrops(
            listOf(CropTranscribeInput("Mon/col1", "image/png", "JVBERi0xLjcK")),
        ) as RepairOutcome.Failure
        assertTrue(magicPdf.error is ScannerError.InvalidRequest)
        assertEquals(0, networkCalls)
    }

    @Test
    fun transcribeCrops_rejectsObfuscatedPdfDataUrlMismatchAndTruncatedBase64BeforeNetwork() = runTest {
        var networkCalls = 0
        val client = clientWith { chain ->
            networkCalls++
            jsonResponse(chain, 200, readFixture("success_transcribe_crops.json"))
        }

        val encoder = java.util.Base64.getEncoder()
        val pngBase64 = "iVBORw0KGgo="
        val webpBase64 = encoder.encodeToString("RIFF\u0000\u0000\u0000\u0000WEBP".toByteArray(Charsets.ISO_8859_1))
        val pdfBase64 = encoder.encodeToString("%PDF-1.7\n1 0 obj".toByteArray(Charsets.ISO_8859_1))
        val jpegBase64 = encoder.encodeToString(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0x10, 0x4A, 0x46))

        val badCases = listOf(
            Triple("newline split PDF", "image/png", "J\nVBERi0xLjQKAAAA"),
            Triple("CRLF split PDF", "image/png", "JV\r\nBERi0xLjQKAAAA"),
            Triple("tab split PDF", "image/png", "J\tVBERi0xLjQKAAAA"),
            Triple("space split PDF", "image/png", "J VBERi0xLjQKAAAA"),
            Triple("leading ws PDF", "image/png", "  \n\tJVBERi0xLjQKAAAA"),
            Triple("data:pdf URL", "image/png", "data:application/pdf;base64,$pdfBase64"),
            Triple("data:png URL", "image/png", "data:image/png;base64,$pngBase64"),
            Triple("PNG declared as WebP", "image/webp", pngBase64),
            Triple("WebP declared as PNG", "image/png", webpBase64),
            Triple("truncated base64", "image/png", "iVBORw0KGgo"),
            Triple("PDF declared as PNG", "image/png", pdfBase64),
            Triple("JPEG declared as PNG", "image/png", jpegBase64),
        )

        for ((label, mime, payload) in badCases) {
            val result = client.transcribeCrops(listOf(CropTranscribeInput("Mon/col1", mime, payload)))
            assertTrue("Expected failure for $label but got $result", result is RepairOutcome.Failure)
            assertTrue("Expected InvalidRequest for $label", (result as RepairOutcome.Failure).error is ScannerError.InvalidRequest)
        }
        assertEquals(0, networkCalls)
    }

    @Test
    fun transcribeCrops_requestBodyContainsNoWhitespaceInCanonicalBase64() = runTest {
        var capturedBody = ""
        val client = clientWith { chain ->
            val buf = Buffer()
            chain.request().body?.writeTo(buf)
            capturedBody = buf.readUtf8()
            jsonResponse(chain, 200, readFixture("success_transcribe_crops.json"))
        }

        val outcome = client.transcribeCrops(
            listOf(CropTranscribeInput("Wed/col4", "image/png", " iVBO\r\nRw0K\tGgo= ")),
        )
        assertTrue(outcome is RepairOutcome.Success)
        assertTrue(capturedBody.contains("\"base64Data\":\"iVBORw0KGgo=\""))
        assertFalse(capturedBody.contains("\\n"))
        assertFalse(capturedBody.contains("\\r"))
        assertFalse(capturedBody.contains("\\t"))
    }

    @Test
    fun byokKey_callsGeminiDirectlyWithHeaderAndNeverTouchesWorkerOrUrlQuery() = runTest {
        var seenUrl = ""
        var seenKeyHeader: String? = null
        val client = clientWith(byokKey = "AIza_PERSONAL_SECRET") { chain ->
            seenUrl = chain.request().url.toString()
            seenKeyHeader = chain.request().header(OkHttpScannerClient.HEADER_GEMINI_API_KEY)
            jsonResponse(
                chain,
                200,
                """
                {
                  "candidates": [{
                    "finishReason": "STOP",
                    "content": {
                      "parts": [{
                        "text": "{\"results\":[{\"cellRef\":\"Mon/col2\",\"rawText\":\"CSN101(L)\",\"slots\":[{\"subjectName\":\"Algorithms\",\"componentType\":\"LECTURE\"}]}]}"
                      }]
                    }
                  }]
                }
                """.trimIndent(),
            )
        }

        val outcome = client.repairCells(listOf(CellRepairInput("Mon/col2", "CSN101(L)")))
        assertTrue(outcome is RepairOutcome.Success)
        outcome as RepairOutcome.Success
        assertEquals("gemini-byok", outcome.meta.provider)
        assertFalse(outcome.meta.degraded)
        assertTrue(seenUrl.startsWith("https://gemini.test/v1beta/models/"))
        assertFalse(seenUrl.contains("key="))
        assertFalse(seenUrl.contains("AIza_PERSONAL_SECRET"))
        assertEquals("AIza_PERSONAL_SECRET", seenKeyHeader)
    }

    @Test
    fun byokKey_401MapsToInvalidByokKeyWithoutFallback() = runTest {
        var calls = 0
        val client = clientWith(byokKey = "BAD_KEY") { chain ->
            calls++
            jsonResponse(chain, 401, """{"error":{"message":"API key invalid"}}""")
        }

        val outcome = client.repairCells(listOf(CellRepairInput("Mon/col2", "CSN101(L)")))
        assertTrue(outcome is RepairOutcome.Failure)
        assertTrue((outcome as RepairOutcome.Failure).error is ScannerError.InvalidByokKey)
        assertEquals(1, calls)
        assertNull(outcome.meta?.cached?.takeIf { it })
    }

    @Test
    fun workerV2_honorsHttpStatusBeforeParsingAndRequiresSchemaVersion2() = runTest {
        val fakeOkPayload = readFixture("success_repair_cells.json")

        // 401 and 403 -> Unauthorized (even if body has ok:true or HTML), never daily-limit copy
        for (status in listOf(401, 403)) {
            val client = clientWith { jsonResponse(it, status, fakeOkPayload) }
            val outcome = client.repairCells(listOf(CellRepairInput("Mon/col1", "abc"))) as RepairOutcome.Failure
            assertTrue("Expected Unauthorized for HTTP $status", outcome.error is ScannerError.Unauthorized)
            assertEquals(ScannerError.UNAUTHORIZED_MESSAGE, outcome.error.userMessage())
            assertFalse(outcome.error.userMessage().contains("daily", ignoreCase = true))
        }

        // 429 HTML/empty body -> RateLimited (not lost, not UpstreamFailure)
        val html429 = clientWith {
            Response.Builder()
                .request(it.request())
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .message("Too Many Requests")
                .header("Retry-After", "45")
                .body("<html>429</html>".toResponseBody("text/html".toMediaType()))
                .build()
        }
        val html429Outcome = html429.repairCells(listOf(CellRepairInput("Mon/col1", "abc"))) as RepairOutcome.Failure
        assertTrue(html429Outcome.error is ScannerError.RateLimited)
        assertEquals(45, (html429Outcome.error as ScannerError.RateLimited).retryAfterSec)

        // 500 with ok:true body -> UpstreamFailure (status checked before body)
        val okIn500 = clientWith { jsonResponse(it, 500, fakeOkPayload) }
        val okIn500Outcome = okIn500.repairCells(listOf(CellRepairInput("Mon/col1", "abc")))
        assertTrue(okIn500Outcome is RepairOutcome.Failure)
        assertTrue((okIn500Outcome as RepairOutcome.Failure).error is ScannerError.UpstreamFailure)

        // 502 HTML error body -> UpstreamFailure
        val html502 = clientWith {
            Response.Builder()
                .request(it.request())
                .protocol(Protocol.HTTP_1_1)
                .code(502)
                .message("Bad Gateway")
                .body("<html><body>502 Bad Gateway</body></html>".toResponseBody("text/html".toMediaType()))
                .build()
        }
        val html502Outcome = html502.repairCells(listOf(CellRepairInput("Mon/col1", "abc")))
        assertTrue(html502Outcome is RepairOutcome.Failure)
        assertTrue((html502Outcome as RepairOutcome.Failure).error is ScannerError.UpstreamFailure)

        // 200 with wrong schemaVersion (1) -> UpstreamFailure
        val wrongSchema = fakeOkPayload.replace("\"schemaVersion\": 2", "\"schemaVersion\": 1")
        val wrongSchemaOutcome = clientWith { jsonResponse(it, 200, wrongSchema) }
            .repairCells(listOf(CellRepairInput("Mon/col1", "abc")))
        assertTrue(wrongSchemaOutcome is RepairOutcome.Failure)
        assertTrue((wrongSchemaOutcome as RepairOutcome.Failure).error is ScannerError.UpstreamFailure)

        // 200 with missing schemaVersion -> UpstreamFailure
        val missingSchema = fakeOkPayload.replace(",\n    \"schemaVersion\": 2", "")
        val missingSchemaOutcome = clientWith { jsonResponse(it, 200, missingSchema) }
            .repairCells(listOf(CellRepairInput("Mon/col1", "abc")))
        assertTrue(missingSchemaOutcome is RepairOutcome.Failure)
        assertTrue((missingSchemaOutcome as RepairOutcome.Failure).error is ScannerError.UpstreamFailure)

        // 200 with HTML body -> UpstreamFailure
        val html200 = clientWith {
            Response.Builder()
                .request(it.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("<html>login</html>".toResponseBody("text/html".toMediaType()))
                .build()
        }.repairCells(listOf(CellRepairInput("Mon/col1", "abc")))
        assertTrue(html200 is RepairOutcome.Failure)
        assertTrue((html200 as RepairOutcome.Failure).error is ScannerError.UpstreamFailure)

        // 200 with empty body -> UpstreamFailure
        val empty200 = clientWith { jsonResponse(it, 200, "") }
            .repairCells(listOf(CellRepairInput("Mon/col1", "abc")))
        assertTrue(empty200 is RepairOutcome.Failure)
        assertTrue((empty200 as RepairOutcome.Failure).error is ScannerError.UpstreamFailure)
    }

    @Test
    fun appTokenHeader_sentOnlyWhenConfiguredAnd401UnauthorizedMapsCleanly() = runTest {
        var headerWhenEmpty: String? = "SENTINEL"
        val emptyClient = clientWith(appToken = "") { chain ->
            headerWhenEmpty = chain.request().header(OkHttpScannerClient.HEADER_APP_TOKEN)
            jsonResponse(chain, 200, readFixture("success_repair_cells.json"))
        }
        emptyClient.repairCells(listOf(CellRepairInput("Mon/col1", "abc")))
        assertNull(headerWhenEmpty)

        var headerWhenSet: String? = null
        val tokenClient = clientWith(appToken = "tok_test_123") { chain ->
            headerWhenSet = chain.request().header(OkHttpScannerClient.HEADER_APP_TOKEN)
            jsonResponse(
                chain,
                401,
                """{"ok":false,"error":{"kind":"unauthorized","message":"Unauthorized client."},"meta":{"requestId":"r1","provider":"worker","model":"none","degraded":false,"latencyMs":1,"schemaVersion":2}}""",
            )
        }
        val outcome = tokenClient.repairCells(listOf(CellRepairInput("Mon/col1", "abc"))) as RepairOutcome.Failure
        assertEquals("tok_test_123", headerWhenSet)
        assertTrue(outcome.error is ScannerError.Unauthorized)
        assertEquals(ScannerError.UNAUTHORIZED_MESSAGE, outcome.error.userMessage())
        assertFalse(outcome.error.userMessage().contains("daily", ignoreCase = true))
    }
}
