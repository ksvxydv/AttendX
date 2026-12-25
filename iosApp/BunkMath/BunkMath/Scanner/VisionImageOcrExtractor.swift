import BunkMathShared
import CoreGraphics
import Foundation
import UIKit
import Vision

/// On-device Apple Vision OCR adapter conforming to `:shared`'s `CellOcrSource`.
///
/// Runs 100% locally with zero network calls using `VNRecognizeTextRequest` (`.accurate` level).
nonisolated final class VisionCellOcrSource: NSObject, CellOcrSource, @unchecked Sendable {

    func recognizeCrop(
        crop: GrayscaleImage,
        upscaleFactor: Int32,
        paddingPx: Int32,
        completionHandler: @escaping @Sendable (CellOcrResult?, (any Error)?) -> Void
    ) {
        let scale = max(Int(upscaleFactor), 1)
        let pad = max(Int(paddingPx), 0)
        guard let cgImage = VisionImageOcrExtractor.makePaddedGrayscaleCGImage(
            from: crop,
            upscaleFactor: scale,
            paddingPx: pad
        ) else {
            completionHandler(
                CellOcrResult(
                    words: [],
                    rawText: "",
                    confidence: nil,
                    failed: true,
                    errorMessage: "Failed to build CGImage for cell crop."
                ),
                nil
            )
            return
        }

        let result = VisionImageOcrExtractor.runAccurateTextRecognition(
            on: cgImage,
            cropWidth: Int(crop.width),
            cropHeight: Int(crop.height),
            upscaleFactor: scale,
            paddingPx: pad
        )
        completionHandler(result, nil)
    }

    func recognizeRegion(
        region: GrayscaleImage,
        paddingPx: Int32,
        completionHandler: @escaping @Sendable (CellOcrResult?, (any Error)?) -> Void
    ) {
        recognizeCrop(crop: region, upscaleFactor: 1, paddingPx: paddingPx, completionHandler: completionHandler)
    }

    func close() {
        // Apple Vision manages its own internal compute pools.
    }
}

/// On-device `Vision` + `CoreGraphics` pipeline adapter feeding `:shared`'s `ImageTimetablePipeline`
/// (including `ImageQualityGate`, `ImageGridDetector`, `BorderlessCardGridDetector`, and `TransposedTableDetector`).
nonisolated enum VisionImageOcrExtractor {

    /// Runs the full Tier-1 on-device image scan pipeline on a `UIImage`.
    static func process(
        image: UIImage,
        pageNumber: Int = 1,
        selectedSection: String? = nil,
        selectedBatch: String? = nil,
        defaultLabUnits: Int = 1,
        onStage: @escaping @Sendable (ImagePipelineStage) -> Void = { _ in }
    ) async -> (outcome: (any ImagePipelineResult)?, error: Error?) {
        guard let normalized = normalizeOrientationAndSize(image, maxEdgePx: 2200),
              let cgImage = normalized.cgImage,
              let colorImage = makeColorImage(from: cgImage) else {
            return (nil, NSError(domain: "BunkMath.Vision", code: -1, userInfo: [NSLocalizedDescriptionKey: "Could not decode image pixels."]))
        }

        let grayscale = colorImage.toGrayscale()
        let ocrSource = VisionCellOcrSource()

        return await withCheckedContinuation { continuation in
            ImageTimetablePipeline.shared.process(
                image: grayscale,
                ocrSource: ocrSource,
                pageNumber: Int32(pageNumber),
                selectedSection: selectedSection,
                selectedBatch: selectedBatch,
                defaultLabUnits: Int32(defaultLabUnits),
                cropUpscaleFactor: 2,
                colorImage: colorImage,
                onStage: onStage
            ) { result, error in
                continuation.resume(returning: (result, error))
            }
        }
    }

    /// Encodes a `UIImage` as a lossless PNG strictly under `maxRawBytes` (downscaling gracefully
    /// so base64 JSON fits within Worker v2's `MAX_BODY_BYTES = 1.26 MB` budget).
    static func encodeAsLosslessPNG(
        _ image: UIImage,
        maxRawBytes: Int = 820_000,
        maxEdgePx: CGFloat = 1800
    ) -> Data? {
        guard let base = normalizeOrientationAndSize(image, maxEdgePx: maxEdgePx) else {
            return nil
        }

        var edgeCap = maxEdgePx
        for _ in 0..<6 {
            guard let candidate = resizeIfNeeded(base, maxEdgePx: edgeCap),
                  let data = candidate.pngData() else {
                return nil
            }
            if data.count <= maxRawBytes {
                return data
            }
            edgeCap *= 0.80
        }

        // Last resort at smaller edge cap so we never exceed Worker budget silently.
        if let small = resizeIfNeeded(base, maxEdgePx: 640),
           let data = small.pngData(),
           data.count <= maxRawBytes {
            return data
        }
        return nil
    }

    /// Builds a packed ARGB `BunkMathShared.ColorImage` from a `CGImage`.
    static func makeColorImage(from cgImage: CGImage) -> ColorImage? {
        let width = cgImage.width
        let height = cgImage.height
        guard width > 0, height > 0 else { return nil }

        let bytesPerPixel = 4
        let bytesPerRow = width * bytesPerPixel
        var rgba = [UInt8](repeating: 255, count: height * bytesPerRow)

        let colorSpace = CGColorSpaceCreateDeviceRGB()
        let bitmapInfo = CGImageAlphaInfo.premultipliedLast.rawValue | CGBitmapInfo.byteOrder32Big.rawValue
        guard let ctx = CGContext(
            data: &rgba,
            width: width,
            height: height,
            bitsPerComponent: 8,
            bytesPerRow: bytesPerRow,
            space: colorSpace,
            bitmapInfo: bitmapInfo
        ) else {
            return nil
        }

        // Composite onto white paper background first so transparent PNGs become crisp.
        ctx.setFillColor(red: 1, green: 1, blue: 1, alpha: 1)
        ctx.fill(CGRect(x: 0, y: 0, width: width, height: height))
        ctx.draw(cgImage, in: CGRect(x: 0, y: 0, width: width, height: height))

        let pixelCount = width * height
        let argb = KotlinIntArray(size: Int32(pixelCount))
        for i in 0..<pixelCount {
            let offset = i * 4
            let r = Int32(rgba[offset])
            let g = Int32(rgba[offset + 1])
            let b = Int32(rgba[offset + 2])
            let a = Int32(rgba[offset + 3])
            let packed = (a << 24) | (r << 16) | (g << 8) | b
            argb.set(index: Int32(i), value: packed)
        }

        return ColorImage(width: Int32(width), height: Int32(height), argb: argb)
    }

    /// Upsamples a `GrayscaleImage` crop with white padding for sharp Apple Vision OCR recognition.
    static func makePaddedGrayscaleCGImage(
        from crop: GrayscaleImage,
        upscaleFactor: Int,
        paddingPx: Int
    ) -> CGImage? {
        let srcW = Int(crop.width)
        let srcH = Int(crop.height)
        guard srcW > 0, srcH > 0 else { return nil }

        let dstW = srcW * upscaleFactor
        let dstH = srcH * upscaleFactor
        let canvasW = dstW + paddingPx * 2
        let canvasH = dstH + paddingPx * 2

        var pixels = [UInt8](repeating: 255, count: canvasW * canvasH)
        let luma = crop.luma

        for y in 0..<srcH {
            for x in 0..<srcW {
                let raw = luma.get(index: Int32(y * srcW + x))
                let byte = UInt8(bitPattern: raw)
                for sy in 0..<upscaleFactor {
                    let cy = paddingPx + y * upscaleFactor + sy
                    let rowStart = cy * canvasW + paddingPx + x * upscaleFactor
                    for sx in 0..<upscaleFactor {
                        pixels[rowStart + sx] = byte
                    }
                }
            }
        }

        let colorSpace = CGColorSpaceCreateDeviceGray()
        guard let provider = CGDataProvider(data: Data(pixels) as CFData) else {
            return nil
        }

        return CGImage(
            width: canvasW,
            height: canvasH,
            bitsPerComponent: 8,
            bitsPerPixel: 8,
            bytesPerRow: canvasW,
            space: colorSpace,
            bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.none.rawValue),
            provider: provider,
            decode: nil,
            shouldInterpolate: false,
            intent: .defaultIntent
        )
    }

    /// Runs `VNRecognizeTextRequest` (`.accurate`) on a padded crop and maps word boxes back to
    /// unpadded crop-local top-left coordinates.
    static func runAccurateTextRecognition(
        on cgImage: CGImage,
        cropWidth: Int,
        cropHeight: Int,
        upscaleFactor: Int,
        paddingPx: Int
    ) -> CellOcrResult {
        let request = VNRecognizeTextRequest()
        request.recognitionLevel = .accurate
        request.usesLanguageCorrection = false
        request.minimumTextHeight = 0.0

        let handler = VNImageRequestHandler(cgImage: cgImage, options: [:])
        do {
            try handler.perform([request])
        } catch {
            return CellOcrResult(
                words: [],
                rawText: "",
                confidence: nil,
                failed: true,
                errorMessage: error.localizedDescription
            )
        }

        let observations = request.results ?? []
        let canvasW = Double(cgImage.width)
        let canvasH = Double(cgImage.height)
        let scale = Double(max(upscaleFactor, 1))
        let pad = Double(max(paddingPx, 0))

        var words: [OcrWord] = []
        var lines: [String] = []
        var confSum: Float = 0
        var confCount = 0

        for obs in observations {
            guard let candidate = obs.topCandidates(1).first else { continue }
            let lineText = candidate.string.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !lineText.isEmpty else { continue }
            lines.append(lineText)
            confSum += candidate.confidence
            confCount += 1

            // Split line into word tokens with Vision sub-range bounding boxes.
            let nsLine = lineText as NSString
            let tokens = lineText.split(whereSeparator: { $0.isWhitespace })
            var searchStart = 0

            for tokenSub in tokens {
                let token = String(tokenSub)
                let searchRange = NSRange(location: searchStart, length: nsLine.length - searchStart)
                let foundRange = nsLine.range(of: token, options: [], range: searchRange)
                guard foundRange.location != NSNotFound,
                      let swiftRange = Range(foundRange, in: lineText) else {
                    continue
                }
                searchStart = foundRange.location + foundRange.length

                let boxRect: CGRect
                if let tokenBox = try? candidate.boundingBox(for: swiftRange) {
                    boxRect = tokenBox.boundingBox
                } else {
                    boxRect = obs.boundingBox
                }

                // Vision bounding boxes are normalized (0..1) with bottom-left origin.
                let px0 = boxRect.minX * canvasW
                let px1 = boxRect.maxX * canvasW
                let py0 = (1.0 - boxRect.maxY) * canvasH
                let py1 = (1.0 - boxRect.minY) * canvasH

                let localX0 = max(0, min(Double(cropWidth), (px0 - pad) / scale))
                let localX1 = max(localX0 + 0.5, min(Double(cropWidth), (px1 - pad) / scale))
                let localY0 = max(0, min(Double(cropHeight), (py0 - pad) / scale))
                let localY1 = max(localY0 + 0.5, min(Double(cropHeight), (py1 - pad) / scale))

                words.append(OcrWord(text: token, x0: localX0, y0: localY0, x1: localX1, y1: localY1))
            }
        }

        let avgConf = confCount > 0 ? KotlinFloat(value: confSum / Float(confCount)) : nil
        return CellOcrResult(
            words: words,
            rawText: lines.joined(separator: "\n"),
            confidence: avgConf,
            failed: false,
            errorMessage: nil
        )
    }

    // MARK: - Image Normalization Helpers

    static func normalizeOrientationAndSize(_ image: UIImage, maxEdgePx: CGFloat) -> UIImage? {
        let size = image.size
        guard size.width > 0, size.height > 0 else { return nil }
        let longest = max(size.width, size.height)
        let factor = longest > maxEdgePx ? (maxEdgePx / longest) : 1.0
        let targetSize = CGSize(
            width: max(1, (size.width * factor).rounded()),
            height: max(1, (size.height * factor).rounded())
        )
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1.0
        format.opaque = true
        let renderer = UIGraphicsImageRenderer(size: targetSize, format: format)
        return renderer.image { ctx in
            UIColor.white.setFill()
            ctx.fill(CGRect(origin: .zero, size: targetSize))
            image.draw(in: CGRect(origin: .zero, size: targetSize))
        }
    }

    private static func resizeIfNeeded(_ image: UIImage, maxEdgePx: CGFloat) -> UIImage? {
        let longest = max(image.size.width, image.size.height)
        if longest <= maxEdgePx {
            return image
        }
        return normalizeOrientationAndSize(image, maxEdgePx: maxEdgePx)
    }
}
