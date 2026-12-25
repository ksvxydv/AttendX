import BunkMathShared
import Foundation
import UIKit

/// Input image payload passed to `IOSScannerClient.parseTimetableImage`.
nonisolated struct IOSFullImageInput: Equatable, Sendable {
    let mimeType: String
    let base64Data: String
    let pageHint: String?

    init(mimeType: String = "image/png", base64Data: String, pageHint: String? = nil) {
        self.mimeType = mimeType
        self.base64Data = base64Data
        self.pageHint = pageHint
    }
}

/// Metadata accompanying a Tier-2 AI Vision response.
nonisolated struct IOSRepairMeta: Equatable, Sendable {
    let requestId: String
    let provider: String
    let model: String
    let degraded: Bool
    let latencyMs: Int64
    let cached: Bool
    let schemaVersion: Int
}

/// Structured errors returned by `IOSScannerClient`.
nonisolated enum IOSScannerError: Error, LocalizedError, Equatable, Sendable {
    case invalidRequest(String)
    case invalidByokKey(String)
    case unauthorized(String?)
    case rateLimited(retryAfterSec: Int?, detail: String?)
    case quotaExceeded(scope: String, retryAfterSec: Int?, detail: String?)
    case serviceBusy(retryAfterSec: Int?, detail: String?)
    case upstreamFailure(String)
    case offline
    case timeout

    var errorDescription: String? {
        switch self {
        case .invalidRequest(let message):
            message
        case .invalidByokKey(let message):
            message
        case .unauthorized(let detail):
            detail ?? "AI Vision request was unauthorized."
        case .rateLimited(let retry, let detail):
            if let retry {
                detail ?? "Rate limit reached. Try again in \(retry)s."
            } else {
                detail ?? "Rate limit reached. Please try again shortly."
            }
        case .quotaExceeded(let scope, _, let detail):
            detail ?? "AI Vision \(scope) quota exceeded. Add a personal Gemini API key in Settings or try later."
        case .serviceBusy(_, let detail):
            detail ?? "AI Vision service is temporarily busy. Please retry."
        case .upstreamFailure(let message):
            message
        case .offline:
            "No internet connection. On-device scanning remains available offline."
        case .timeout:
            "AI Vision request timed out. Please retry."
        }
    }
}

/// Final validated outcome of a Tier-2 AI Vision scan.
nonisolated enum IOSAiVisionOutcome {
    case success(scanResult: ScanResult, meta: IOSRepairMeta)
    case failure(error: IOSScannerError, meta: IOSRepairMeta?)
}

/// Native `URLSession` client speaking BunkMath's live Cloudflare Worker v2 contract
/// (`schemaVersion = 2`, mode `parse-timetable-image`) or routing directly to Google Gemini
/// over HTTPS when the user saves an optional BYOK key in Keychain.
///
/// Guardrails:
/// - **Strictly opt-in** (called only on explicit user action).
/// - **PDFs are NEVER uploaded** (raw bytes magic-checked; only validated PNG/WebP accepted).
/// - **BYOK keys are passed strictly via `x-goog-api-key` header** (never in URL query strings).
/// - **Enforces `MAX_BODY_BYTES = 1_260_000` (1.26 MB) and `MAX_FULL_IMAGES = 2`.**
/// - **Validates every response deterministically through `:shared`'s `AiTimetableValidator`**
///   (never emitting `Confidence.GREEN`).
nonisolated final class IOSScannerClient: @unchecked Sendable {

    static let defaultWorkerURL = "https://bunkmath-scanner.ksvcodes.workers.dev/parse-timetable-image"
    static let defaultGeminiBaseURL = "https://generativelanguage.googleapis.com/v1beta"
    static let defaultPrimaryModel = "gemini-3.8-flash"
    static let defaultFallbackModel = "gemini-3.5-flash-lite"

    static let headerClient = "X-BunkMath-Client"
    static let headerClientValue = "bunkmath-ios"
    static let headerInstallId = "X-BunkMath-Install-Id"
    static let headerGeminiApiKey = "x-goog-api-key"

    static let schemaVersion = 2
    static let modeParseTimetableImage = "parse-timetable-image"
    static let maxFullImages = 2
    static let maxBodyBytes = 1_260_000

    private static let allowedMimes: Set<String> = ["image/png", "image/webp"]
    private static let pdfBase64Magic = "JVBERi0"
    private static let pngMagic: [UInt8] = [0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A]
    private static let installIdKey = "bunkmath.ios.installId"

    private let session: URLSession
    private let byokKeyStore: any ByokKeyStoring
    private let workerURL: String
    private let geminiBaseURL: String
    private let primaryModel: String
    private let fallbackModel: String
    private let installIdProvider: @Sendable () -> String

    init(
        session: URLSession? = nil,
        byokKeyStore: any ByokKeyStoring = IOSKeychainStore.shared,
        workerURL: String = IOSScannerClient.defaultWorkerURL,
        geminiBaseURL: String = IOSScannerClient.defaultGeminiBaseURL,
        primaryModel: String = IOSScannerClient.defaultPrimaryModel,
        fallbackModel: String = IOSScannerClient.defaultFallbackModel,
        installIdProvider: (@Sendable () -> String)? = nil
    ) {
        if let session {
            self.session = session
        } else {
            let config = URLSessionConfiguration.ephemeral
            config.timeoutIntervalForRequest = 45
            config.timeoutIntervalForResource = 60
            self.session = URLSession(configuration: config)
        }
        self.byokKeyStore = byokKeyStore
        self.workerURL = workerURL
        self.geminiBaseURL = geminiBaseURL
        self.primaryModel = primaryModel
        self.fallbackModel = fallbackModel
        self.installIdProvider = installIdProvider ?? { Self.defaultInstallId() }
    }

    // MARK: - Public API

    /// Prepares up to 2 `UIImage`s into lossless PNG `IOSFullImageInput` payloads strictly fitting
    /// inside Worker v2's `MAX_BODY_BYTES` budget (`1.26 MB`).
    static func prepareImagesForUpload(_ images: [UIImage], maxBodyBytes: Int = maxBodyBytes) -> [IOSFullImageInput] {
        let limited = Array(images.prefix(maxFullImages))
        guard !limited.isEmpty else { return [] }
        // Reserve overhead for JSON envelope and base64 4/3 expansion.
        let perImageRawLimit = limited.count == 1 ? 820_000 : 410_000
        var prepared: [IOSFullImageInput] = []
        prepared.reserveCapacity(limited.count)

        for (idx, image) in limited.enumerated() {
            guard let pngData = VisionImageOcrExtractor.encodeAsLosslessPNG(
                image,
                maxRawBytes: perImageRawLimit,
                maxEdgePx: limited.count == 1 ? 1800 : 1400
            ) else {
                continue
            }
            let base64 = pngData.base64EncodedString()
            prepared.append(
                IOSFullImageInput(
                    mimeType: "image/png",
                    base64Data: base64,
                    pageHint: limited.count > 1 ? "Image \(idx + 1)" : nil
                )
            )
        }
        return prepared
    }

    /// Calls opt-in Tier-2 AI Vision (`parse-timetable-image`) using direct BYOK Gemini if a key is
    /// stored in Keychain, otherwise BunkMath's Cloudflare Worker v2.
    func parseTimetableImage(
        images: [IOSFullImageInput],
        hint: String? = nil,
        defaultLabUnits: Int = 1
    ) async -> IOSAiVisionOutcome {
        do {
            let sanitized = try Self.validateImages(images)
            let byokKey = byokKeyStore.getKey()

            if let byokKey, !byokKey.isEmpty {
                let primary = await executeGeminiDirect(
                    images: sanitized,
                    hint: hint,
                    apiKey: byokKey,
                    model: primaryModel,
                    degraded: false,
                    defaultLabUnits: defaultLabUnits
                )
                if case .success = primary { return primary }
                if case .failure(let error, _) = primary,
                   !fallbackModel.isEmpty,
                   fallbackModel != primaryModel,
                   Self.shouldFallback(for: error) {
                    return await executeGeminiDirect(
                        images: sanitized,
                        hint: hint,
                        apiKey: byokKey,
                        model: fallbackModel,
                        degraded: true,
                        defaultLabUnits: defaultLabUnits
                    )
                }
                return primary
            } else {
                return await executeWorkerV2(
                    images: sanitized,
                    hint: hint,
                    defaultLabUnits: defaultLabUnits
                )
            }
        } catch let error as IOSScannerError {
            return .failure(error: error, meta: nil)
        } catch {
            return .failure(error: .invalidRequest(error.localizedDescription), meta: nil)
        }
    }

    // MARK: - Request Builders (Internal for Unit Testing)

    func buildWorkerV2Request(images: [IOSFullImageInput], hint: String? = nil) throws -> URLRequest {
        let validated = try Self.validateImages(images)
        guard let url = URL(string: workerURL) else {
            throw IOSScannerError.invalidRequest("Invalid Worker URL configuration.")
        }

        let dto = WorkerV2Request(
            schemaVersion: Self.schemaVersion,
            mode: Self.modeParseTimetableImage,
            images: validated.map {
                WorkerV2FullImage(mimeType: $0.mimeType, base64Data: $0.base64Data, pageHint: $0.pageHint)
            },
            hint: hint?.trimmingCharacters(in: .whitespacesAndNewlines).nonEmpty.map { String($0.prefix(240)) }
        )
        let bodyData = try JSONEncoder().encode(dto)
        guard bodyData.count <= Self.maxBodyBytes else {
            throw IOSScannerError.invalidRequest("Timetable image payload exceeds the 1.26 MB upload limit.")
        }

        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.httpBody = bodyData
        request.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        request.setValue(Self.headerClientValue, forHTTPHeaderField: Self.headerClient)
        request.setValue(installIdProvider(), forHTTPHeaderField: Self.headerInstallId)
        return request
    }

    func buildGeminiDirectRequest(
        images: [IOSFullImageInput],
        hint: String? = nil,
        apiKey: String,
        model: String
    ) throws -> URLRequest {
        let validated = try Self.validateImages(images)
        let trimmedKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedKey.isEmpty else {
            throw IOSScannerError.invalidByokKey("Gemini API key is empty.")
        }

        let trimmedBase = geminiBaseURL.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(trimmedBase)/models/\(model):generateContent") else {
            throw IOSScannerError.invalidRequest("Invalid Gemini endpoint URL.")
        }

        let bodyData = try Self.encodeGeminiBody(images: validated, hint: hint)
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.httpBody = bodyData
        request.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        // Non-negotiable: API key travels STRICTLY in header, NEVER in URL query string.
        request.setValue(trimmedKey, forHTTPHeaderField: Self.headerGeminiApiKey)
        return request
    }

    // MARK: - Response Parsing & AiTimetableValidator Integration

    static func parseWorkerV2Response(
        statusCode: Int,
        data: Data,
        retryAfterHeader: String? = nil,
        defaultLabUnits: Int = 1
    ) -> IOSAiVisionOutcome {
        let headerRetry = parseRetryAfter(retryAfterHeader)
        let envelope = try? JSONDecoder().decode(WorkerV2FullImageResponse.self, from: data)
        let meta = envelope?.meta?.toDomain()

        if statusCode == 401 || statusCode == 403 {
            return .failure(error: .unauthorized(envelope?.error?.message), meta: meta)
        }
        if statusCode == 429 {
            let err = envelope?.error
            let kind = err?.kind.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if kind == "quota" {
                return .failure(
                    error: .quotaExceeded(
                        scope: err?.quota?.scope ?? "daily",
                        retryAfterSec: err?.retryAfterSec ?? headerRetry,
                        detail: err?.message
                    ),
                    meta: meta
                )
            }
            return .failure(
                error: .rateLimited(retryAfterSec: err?.retryAfterSec ?? headerRetry, detail: err?.message),
                meta: meta
            )
        }
        if (500...599).contains(statusCode) {
            let err = envelope?.error
            if err?.kind.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() == "busy" {
                return .failure(
                    error: .serviceBusy(retryAfterSec: err?.retryAfterSec ?? headerRetry, detail: err?.message),
                    meta: meta
                )
            }
            return .failure(
                error: .upstreamFailure(err?.message ?? "AI Vision server error (\(statusCode))."),
                meta: meta
            )
        }
        if !(200...299).contains(statusCode) {
            let msg = envelope?.error?.message ?? (statusCode == 413
                ? "Timetable image is too large to upload."
                : "AI Vision request failed (\(statusCode)).")
            return .failure(error: .invalidRequest(msg), meta: meta)
        }

        guard let envelope, let resolvedMeta = meta else {
            return .failure(error: .upstreamFailure("Could not decode AI Vision response envelope."), meta: meta)
        }
        guard envelope.ok, let payloadDto = envelope.data else {
            return .failure(
                error: .upstreamFailure(envelope.error?.message ?? "AI Vision returned no timetable data."),
                meta: resolvedMeta
            )
        }

        let scanResult = validatePayload(
            payloadDto.toKotlinPayload(),
            degraded: resolvedMeta.degraded,
            defaultLabUnits: defaultLabUnits
        )
        return .success(scanResult: scanResult, meta: resolvedMeta)
    }

    static func parseGeminiResponse(
        statusCode: Int,
        data: Data,
        model: String,
        degraded: Bool,
        latencyMs: Int64,
        retryAfterHeader: String? = nil,
        defaultLabUnits: Int = 1
    ) -> IOSAiVisionOutcome {
        let meta = IOSRepairMeta(
            requestId: "byok_\(UUID().uuidString)",
            provider: "gemini-byok",
            model: model,
            degraded: degraded,
            latencyMs: max(0, latencyMs),
            cached: false,
            schemaVersion: schemaVersion
        )

        if statusCode == 401 || statusCode == 403 {
            return .failure(error: .invalidByokKey("Gemini rejected the configured API key."), meta: meta)
        }
        if statusCode == 429 {
            return .failure(
                error: .quotaExceeded(scope: "API", retryAfterSec: parseRetryAfter(retryAfterHeader) ?? 60, detail: nil),
                meta: meta
            )
        }
        if statusCode == 502 || statusCode == 503 || statusCode == 504 {
            return .failure(
                error: .serviceBusy(retryAfterSec: parseRetryAfter(retryAfterHeader) ?? 15, detail: nil),
                meta: meta
            )
        }
        guard (200...299).contains(statusCode) else {
            return .failure(error: .upstreamFailure("Gemini returned an error (\(statusCode))."), meta: meta)
        }

        do {
            guard let root = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let candidates = root["candidates"] as? [[String: Any]],
                  let first = candidates.first else {
                return .failure(error: .upstreamFailure("Gemini returned no candidates."), meta: meta)
            }
            let finishReason = first["finishReason"] as? String
            guard finishReason == "STOP" else {
                return .failure(
                    error: .upstreamFailure("Gemini output did not finish cleanly (\(finishReason ?? "unknown"))."),
                    meta: meta
                )
            }
            guard let content = first["content"] as? [String: Any],
                  let parts = content["parts"] as? [[String: Any]],
                  let rawText = parts.compactMap({ $0["text"] as? String }).first else {
                return .failure(error: .upstreamFailure("Gemini returned empty content."), meta: meta)
            }

            let cleaned = stripMarkdownCodeFences(rawText)
            guard let jsonData = cleaned.data(using: .utf8) else {
                return .failure(error: .upstreamFailure("Gemini returned non-UTF-8 content."), meta: meta)
            }
            let payloadDto = try JSONDecoder().decode(WorkerV2ParsedTimetable.self, from: jsonData)
            let scanResult = validatePayload(
                payloadDto.toKotlinPayload(),
                degraded: degraded,
                defaultLabUnits: defaultLabUnits
            )
            return .success(scanResult: scanResult, meta: meta)
        } catch {
            return .failure(error: .upstreamFailure("Gemini returned invalid or truncated JSON."), meta: meta)
        }
    }

    static func validatePayload(
        _ payload: AiTimetablePayload,
        degraded: Bool,
        defaultLabUnits: Int
    ) -> ScanResult {
        AiTimetableValidator.shared.validate(
            payload: payload,
            degraded: degraded,
            defaultLabUnits: Int32(defaultLabUnits == 2 ? 2 : 1)
        )
    }

    // MARK: - Private Networking

    private func executeWorkerV2(
        images: [IOSFullImageInput],
        hint: String?,
        defaultLabUnits: Int
    ) async -> IOSAiVisionOutcome {
        let request: URLRequest
        do {
            request = try buildWorkerV2Request(images: images, hint: hint)
        } catch let error as IOSScannerError {
            return .failure(error: error, meta: nil)
        } catch {
            return .failure(error: .invalidRequest(error.localizedDescription), meta: nil)
        }

        do {
            let (data, response) = try await session.data(for: request)
            let http = response as? HTTPURLResponse
            let status = http?.statusCode ?? 0
            let retryAfter = http?.value(forHTTPHeaderField: "Retry-After")
            return Self.parseWorkerV2Response(
                statusCode: status,
                data: data,
                retryAfterHeader: retryAfter,
                defaultLabUnits: defaultLabUnits
            )
        } catch let urlError as URLError {
            return .failure(error: urlError.code == .timedOut ? .timeout : .offline, meta: nil)
        } catch {
            return .failure(error: .offline, meta: nil)
        }
    }

    private func executeGeminiDirect(
        images: [IOSFullImageInput],
        hint: String?,
        apiKey: String,
        model: String,
        degraded: Bool,
        defaultLabUnits: Int
    ) async -> IOSAiVisionOutcome {
        let request: URLRequest
        do {
            request = try buildGeminiDirectRequest(images: images, hint: hint, apiKey: apiKey, model: model)
        } catch let error as IOSScannerError {
            return .failure(error: error, meta: nil)
        } catch {
            return .failure(error: .invalidRequest(error.localizedDescription), meta: nil)
        }

        let started = Date()
        do {
            let (data, response) = try await session.data(for: request)
            let latencyMs = Int64((Date().timeIntervalSince(started) * 1000.0).rounded())
            let http = response as? HTTPURLResponse
            let status = http?.statusCode ?? 0
            let retryAfter = http?.value(forHTTPHeaderField: "Retry-After")
            return Self.parseGeminiResponse(
                statusCode: status,
                data: data,
                model: model,
                degraded: degraded,
                latencyMs: latencyMs,
                retryAfterHeader: retryAfter,
                defaultLabUnits: defaultLabUnits
            )
        } catch let urlError as URLError {
            return .failure(error: urlError.code == .timedOut ? .timeout : .offline, meta: nil)
        } catch {
            return .failure(error: .offline, meta: nil)
        }
    }

    // MARK: - Strict Image & Payload Validation

    static func validateImages(_ images: [IOSFullImageInput]) throws -> [IOSFullImageInput] {
        guard !images.isEmpty, images.count <= maxFullImages else {
            throw IOSScannerError.invalidRequest("Select 1 or 2 timetable PNG/WebP images for AI Vision.")
        }

        var validated: [IOSFullImageInput] = []
        validated.reserveCapacity(images.count)

        for img in images {
            let mime = img.mimeType.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if mime.contains("pdf") || !allowedMimes.contains(mime) {
                throw IOSScannerError.invalidRequest("PDF payloads are never uploaded. Only lossless PNG or WebP images are supported.")
            }

            let trimmed = img.base64Data.replacingOccurrences(of: "\\s+", with: "", options: .regularExpression)
            if trimmed.lowercased().hasPrefix("data:") || trimmed.hasPrefix(pdfBase64Magic) {
                throw IOSScannerError.invalidRequest("PDF payloads and data URIs are rejected. Only raw PNG/WebP base64 is accepted.")
            }
            guard let bytes = Data(base64Encoded: trimmed), bytes.count >= 12 else {
                throw IOSScannerError.invalidRequest("Invalid image base64 payload.")
            }
            let sniffed = sniffMime(bytes)
            guard sniffed == mime else {
                throw IOSScannerError.invalidRequest("Image payload bytes do not match declared MIME type '\(mime)'.")
            }

            validated.append(
                IOSFullImageInput(
                    mimeType: mime,
                    base64Data: bytes.base64EncodedString(),
                    pageHint: img.pageHint?.trimmingCharacters(in: .whitespacesAndNewlines).nonEmpty.map { String($0.prefix(120)) }
                )
            )
        }

        return validated
    }

    private static func sniffMime(_ data: Data) -> String? {
        let bytes = [UInt8](data.prefix(12))
        if bytes.count >= pngMagic.count && Array(bytes.prefix(pngMagic.count)) == pngMagic {
            return "image/png"
        }
        if bytes.count >= 12 &&
            bytes[0] == 0x52 && bytes[1] == 0x49 && bytes[2] == 0x46 && bytes[3] == 0x46 &&
            bytes[8] == 0x57 && bytes[9] == 0x45 && bytes[10] == 0x42 && bytes[11] == 0x50 {
            return "image/webp"
        }
        return nil
    }

    private static func shouldFallback(for error: IOSScannerError) -> Bool {
        switch error {
        case .serviceBusy, .quotaExceeded: true
        default: false
        }
    }

    private static func parseRetryAfter(_ header: String?) -> Int? {
        guard let raw = header?.trimmingCharacters(in: .whitespacesAndNewlines),
              let value = Int(raw),
              value > 0 else { return nil }
        return value
    }

    private static func stripMarkdownCodeFences(_ text: String) -> String {
        var result = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if result.hasPrefix("```json") {
            result = String(result.dropFirst(7))
        } else if result.hasPrefix("```") {
            result = String(result.dropFirst(3))
        }
        if result.hasSuffix("```") {
            result = String(result.dropLast(3))
        }
        return result.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func encodeGeminiBody(images: [IOSFullImageInput], hint: String?) throws -> Data {
        let hintLine = hint.map { "User hint: \($0)\n" } ?? ""
        let prompt = """
        You are extracting a complete structured weekly class timetable from the attached image(s) for BunkMath. \
        Support any layout: ruled grids, borderless pastel card tables, transposed days-as-columns tables, 12h AM/PM or 24h times, non-hourly intervals, 1h or 2h lunch breaks, code-less subject names, and bottom faculty directories or two-column legends. \
        dayOfWeek: 1=Monday..7=Sunday. startMinutes/endMinutes: minutes since midnight (0<=start<end<=1440). \
        Skip lunch and non-academic activities (like EAA-B). Keep LECTURE/LAB/TUTORIAL distinct. Strip 'Room:'/'Prof.' prefixes (keep commas inside room names). Expand faculty initials. Never merge adjacent hours if room/instructor/batch/type differs. \
        \(hintLine)Return ONLY strict JSON matching: \
        {"title":"","columns":[{"startMinutes":480,"endMinutes":540,"isLunch":false}],"subjects":[{"code":"","name":"","shortName":""}],"faculty":[{"key":"","fullName":""}],"slots":[{"dayOfWeek":1,"startMinutes":480,"endMinutes":540,"subjectName":"","subjectCode":"","componentType":"LECTURE|LAB|TUTORIAL|OTHER","room":"","instructor":"","batch":"","rawText":"","confidenceHint":"HIGH|MEDIUM|LOW"}]}
        """

        var parts: [[String: Any]] = [["text": prompt]]
        for img in images {
            parts.append([
                "inlineData": [
                    "mimeType": img.mimeType,
                    "data": img.base64Data,
                ],
            ])
        }

        let body: [String: Any] = [
            "contents": [
                [
                    "role": "user",
                    "parts": parts,
                ],
            ],
            "generationConfig": [
                "responseMimeType": "application/json",
                "temperature": 0,
                "maxOutputTokens": 4096,
            ],
        ]
        return try JSONSerialization.data(withJSONObject: body)
    }

    private static func defaultInstallId() -> String {
        let defaults = UserDefaults.standard
        if let existing = defaults.string(forKey: installIdKey), !existing.isEmpty {
            return existing
        }
        let generated = "inst_ios_\(UUID().uuidString.replacingOccurrences(of: "-", with: "").lowercased())"
        defaults.set(generated, forKey: installIdKey)
        return generated
    }
}

// MARK: - Worker v2 Wire DTOs

private nonisolated struct WorkerV2Request: Encodable {
    let schemaVersion: Int
    let mode: String
    let images: [WorkerV2FullImage]
    let hint: String?
}

private nonisolated struct WorkerV2FullImage: Encodable {
    let mimeType: String
    let base64Data: String
    let pageHint: String?
}

private nonisolated struct WorkerV2FullImageResponse: Decodable {
    let ok: Bool
    let data: WorkerV2ParsedTimetable?
    let error: WorkerV2Error?
    let meta: WorkerV2Meta?
}

private nonisolated struct WorkerV2ParsedTimetable: Decodable {
    let title: String?
    let columns: [WorkerV2ParsedColumn]?
    let subjects: [WorkerV2ParsedSubject]?
    let faculty: [WorkerV2ParsedFaculty]?
    let slots: [WorkerV2ParsedSlot]?

    func toKotlinPayload() -> AiTimetablePayload {
        let mappedCols = (columns ?? []).map {
            AiTimetableColumn(
                startMinutes: Int32($0.startMinutes),
                endMinutes: Int32($0.endMinutes),
                isLunch: $0.isLunch ?? false
            )
        }
        let mappedSubjects = (subjects ?? []).map {
            AiTimetableSubject(
                code: $0.code?.trimmingCharacters(in: .whitespacesAndNewlines),
                name: $0.name.trimmingCharacters(in: .whitespacesAndNewlines),
                shortName: $0.shortName?.trimmingCharacters(in: .whitespacesAndNewlines)
            )
        }
        let mappedFaculty = (faculty ?? []).map {
            AiTimetableFaculty(
                key: $0.key.trimmingCharacters(in: .whitespacesAndNewlines),
                fullName: $0.fullName.trimmingCharacters(in: .whitespacesAndNewlines)
            )
        }
        let mappedSlots = (slots ?? []).map {
            AiTimetableSlot(
                dayOfWeek: Int32($0.dayOfWeek),
                startMinutes: Int32($0.startMinutes),
                endMinutes: Int32($0.endMinutes),
                subjectName: $0.subjectName.trimmingCharacters(in: .whitespacesAndNewlines),
                subjectCode: $0.subjectCode?.trimmingCharacters(in: .whitespacesAndNewlines),
                componentTypeRaw: $0.componentType.trimmingCharacters(in: .whitespacesAndNewlines),
                room: $0.room?.trimmingCharacters(in: .whitespacesAndNewlines),
                instructor: $0.instructor?.trimmingCharacters(in: .whitespacesAndNewlines),
                batch: $0.batch?.trimmingCharacters(in: .whitespacesAndNewlines),
                rawText: ($0.rawText ?? "").trimmingCharacters(in: .whitespacesAndNewlines),
                confidenceHint: ($0.confidenceHint ?? "MEDIUM").trimmingCharacters(in: .whitespacesAndNewlines)
            )
        }
        return AiTimetablePayload(
            title: (title ?? "").trimmingCharacters(in: .whitespacesAndNewlines),
            columns: mappedCols,
            subjects: mappedSubjects,
            faculty: mappedFaculty,
            slots: mappedSlots
        )
    }
}

private nonisolated struct WorkerV2ParsedColumn: Decodable {
    let startMinutes: Int
    let endMinutes: Int
    let isLunch: Bool?
}

private nonisolated struct WorkerV2ParsedSubject: Decodable {
    let code: String?
    let name: String
    let shortName: String?
}

private nonisolated struct WorkerV2ParsedFaculty: Decodable {
    let key: String
    let fullName: String
}

private nonisolated struct WorkerV2ParsedSlot: Decodable {
    let dayOfWeek: Int
    let startMinutes: Int
    let endMinutes: Int
    let subjectName: String
    let subjectCode: String?
    let componentType: String
    let room: String?
    let instructor: String?
    let batch: String?
    let rawText: String?
    let confidenceHint: String?
}

private nonisolated struct WorkerV2Error: Decodable {
    let kind: String
    let message: String
    let quota: WorkerV2Quota?
    let retryAfterSec: Int?
}

private nonisolated struct WorkerV2Quota: Decodable {
    let scope: String?
}

private nonisolated struct WorkerV2Meta: Decodable {
    let requestId: String
    let provider: String
    let model: String
    let degraded: Bool?
    let latencyMs: Int64?
    let cached: Bool?
    let schemaVersion: Int?

    func toDomain() -> IOSRepairMeta {
        IOSRepairMeta(
            requestId: requestId,
            provider: provider,
            model: model,
            degraded: degraded ?? false,
            latencyMs: latencyMs ?? 0,
            cached: cached ?? false,
            schemaVersion: schemaVersion ?? 0
        )
    }
}

private extension String {
    nonisolated var nonEmpty: String? {
        isEmpty ? nil : self
    }
}
