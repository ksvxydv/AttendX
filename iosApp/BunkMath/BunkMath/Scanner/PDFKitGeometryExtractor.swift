import BunkMathShared
import CoreGraphics
import Foundation
import PDFKit
import UIKit

/// Result of extracting geometry and page metadata from a local PDF file using `PDFKit`.
nonisolated enum PDFExtractionOutcome {
    case success(PdfDocumentGeometry)
    case failure(kind: PdfErrorKind, message: String)
}

/// Pure on-device PDF geometry extractor powered by `PDFKit` and `CoreGraphics`.
///
/// Converts PDF's bottom-left coordinate origin to top-left origin matching `PdfBox-Android`
/// and `:shared`'s `DeterministicTimetableParser` contract. Never makes network calls.
nonisolated enum PDFKitGeometryExtractor {

    /// Extracts text tokens (with word-level top-left bounding boxes) and vector ruling segments
    /// from a local PDF URL. Drawing limits apply across the whole document, in addition to
    /// the shared file size and page limits.
    static func extract(
        url: URL,
        maxSegments: Int = 16_384,
        maxDrawingOperations: Int = 100_000
    ) -> PDFExtractionOutcome {
        let fm = FileManager.default
        guard fm.fileExists(atPath: url.path) else {
            return .failure(kind: .ioError, message: "PDF file could not be found.")
        }

        let fileSize: Int64
        do {
            let attrs = try fm.attributesOfItem(atPath: url.path)
            fileSize = (attrs[.size] as? NSNumber)?.int64Value ?? 0
        } catch {
            return .failure(kind: .ioError, message: "Could not read PDF file attributes.")
        }

        if fileSize <= 0 {
            return .failure(kind: .emptyFile, message: "The selected PDF file is empty.")
        }
        if fileSize > PdfGeometryLimits.shared.MAX_FILE_BYTES {
            let limitMB = PdfGeometryLimits.shared.MAX_FILE_BYTES / (1024 * 1024)
            return .failure(kind: .fileTooLarge, message: "PDF exceeds the \(limitMB) MB limit.")
        }

        guard let document = PDFDocument(url: url) else {
            return .failure(kind: .corruptOrEncrypted, message: "Could not open PDF. It may be corrupt or encrypted.")
        }
        if document.isLocked {
            return .failure(kind: .corruptOrEncrypted, message: "Password-protected PDFs cannot be scanned offline.")
        }

        let pageCount = document.pageCount
        if pageCount <= 0 {
            return .failure(kind: .emptyFile, message: "The selected PDF has no pages.")
        }
        if Int32(pageCount) > PdfGeometryLimits.shared.MAX_PAGES {
            return .failure(
                kind: .tooManyPages,
                message: "PDF has \(pageCount) pages (limit is \(PdfGeometryLimits.shared.MAX_PAGES) pages)."
            )
        }

        let budget = GeometryBudget(segments: maxSegments, operations: maxDrawingOperations)
        var extractedPages: [ExtractedPdfPage] = []
        extractedPages.reserveCapacity(pageCount)

        for index in 0..<pageCount {
            guard let page = document.page(at: index) else { continue }
            guard let extracted = extractPage(page: page, pageNumber: index + 1, budget: budget) else {
                return .failure(
                    kind: .tooComplex,
                    message: "PDF drawing is too complex to scan. Try a simpler PDF or a screenshot."
                )
            }
            extractedPages.append(extracted)
        }

        let docGeometry = PdfDocumentGeometry(pageCount: Int32(pageCount), pages: extractedPages)
        return .success(docGeometry)
    }

    /// Extracts a single `PDFPage` into an `ExtractedPdfPage` with top-left coordinates.
    private static func extractPage(
        page: PDFPage, pageNumber: Int, budget: GeometryBudget
    ) -> ExtractedPdfPage? {
        let cropBox = page.bounds(for: .cropBox)
        let mediaBox = page.bounds(for: .mediaBox)
        let bounds = cropBox.isEmpty ? mediaBox : cropBox
        let width = Double(max(bounds.width, 1))
        let height = Double(max(bounds.height, 1))

        guard let segments = extractVectorSegments(from: page, bounds: bounds, budget: budget) else {
            return nil
        }
        let words = extractWords(from: page, bounds: bounds)

        var totalChars = 0
        var garbledChars = 0
        for word in words {
            for scalar in word.text.unicodeScalars {
                totalChars += 1
                if scalar.value == 0xFFFD || (scalar.value < 0x20 && scalar.value != 0x09 && scalar.value != 0x0A) {
                    garbledChars += 1
                }
            }
        }

        let geometry = PageGeometry(
            pageNumber: Int32(pageNumber),
            width: width,
            height: height,
            words: words,
            segments: segments
        )
        let metadata = PdfPageMetadata(
            pageNumber: Int32(pageNumber),
            width: width,
            height: height,
            rotationDegrees: Int32(page.rotation),
            totalCharCount: Int32(totalChars),
            visibleCharCount: Int32(max(totalChars - garbledChars, 0)),
            invisibleCharCount: 0,
            garbledCharCount: Int32(garbledChars),
            imageCoverageRatio: 0.0,
            imageCount: 0,
            segmentCount: Int32(segments.count),
            invisibleWords: []
        )
        return ExtractedPdfPage(geometry: geometry, metadata: metadata)
    }

    /// Rasterizes a single 0-based PDF page locally to lossless PNG data strictly within `maxRawBytes`.
    /// Used exclusively for on-device OCR fallback or opt-in AI Vision (raw PDFs are never uploaded).
    static func renderPageAsUIImage(url: URL, pageIndex: Int, dpi: CGFloat = 180, maxEdgePx: CGFloat = 1800) -> UIImage? {
        guard let document = PDFDocument(url: url),
              pageIndex >= 0,
              pageIndex < document.pageCount,
              let page = document.page(at: pageIndex) else {
            return nil
        }
        return renderPageAsUIImage(page: page, dpi: dpi, maxEdgePx: maxEdgePx)
    }

    static func renderPageAsUIImage(page: PDFPage, dpi: CGFloat = 180, maxEdgePx: CGFloat = 1800) -> UIImage? {
        let bounds = page.bounds(for: .cropBox)
        let pageW = max(bounds.width, 1)
        let pageH = max(bounds.height, 1)
        let rawScale = dpi / 72.0
        let rawW = pageW * rawScale
        let rawH = pageH * rawScale
        let longest = max(rawW, rawH)
        let clamp = longest > maxEdgePx ? (maxEdgePx / longest) : 1.0
        let targetSize = CGSize(
            width: max(1, (rawW * clamp).rounded()),
            height: max(1, (rawH * clamp).rounded())
        )

        let format = UIGraphicsImageRendererFormat()
        format.scale = 1.0
        format.opaque = true
        let renderer = UIGraphicsImageRenderer(size: targetSize, format: format)
        return renderer.image { ctx in
            let cg = ctx.cgContext
            cg.setFillColor(UIColor.white.cgColor)
            cg.fill(CGRect(origin: .zero, size: targetSize))

            // Flip CoreGraphics context to PDF coordinates and scale page to target size.
            cg.translateBy(x: 0, y: targetSize.height)
            cg.scaleBy(x: targetSize.width / pageW, y: -(targetSize.height / pageH))
            cg.translateBy(x: -bounds.minX, y: -bounds.minY)
            page.draw(with: .cropBox, to: cg)
        }
    }

    // MARK: - Word Extraction (PDF bottom-left -> top-left)

    private static func extractWords(from page: PDFPage, bounds: CGRect) -> [GeoWord] {
        guard let pageText = page.string, !pageText.isEmpty else {
            return []
        }

        let nsText = pageText as NSString
        let fullLength = nsText.length
        let whitespace = CharacterSet.whitespacesAndNewlines
        var words: [GeoWord] = []
        var cursor = 0

        while cursor < fullLength {
            // Skip whitespace
            while cursor < fullLength {
                let ch = nsText.character(at: cursor)
                if let scalar = UnicodeScalar(ch), !whitespace.contains(scalar) {
                    break
                }
                cursor += 1
            }
            if cursor >= fullLength { break }

            let start = cursor
            while cursor < fullLength {
                let ch = nsText.character(at: cursor)
                if let scalar = UnicodeScalar(ch), whitespace.contains(scalar) {
                    break
                }
                cursor += 1
            }

            let range = NSRange(location: start, length: cursor - start)
            let token = nsText.substring(with: range).trimmingCharacters(in: whitespace)
            guard !token.isEmpty else { continue }

            guard let selection = page.selection(for: range) else { continue }
            let rawRect = selection.bounds(for: page)
            guard !rawRect.isNull, !rawRect.isEmpty, rawRect.width > 0.1, rawRect.height > 0.1 else {
                continue
            }

            let topLeft = pdfRectToTopLeft(rawRect, pageBounds: bounds)
            words.append(
                GeoWord(
                    text: token,
                    x0: topLeft.x0,
                    y0: topLeft.y0,
                    x1: topLeft.x1,
                    y1: topLeft.y1
                )
            )
        }

        return words
    }

    /// Converts a PDFKit bottom-left rectangle into top-left coordinates relative to `pageBounds`.
    static func pdfRectToTopLeft(_ rect: CGRect, pageBounds: CGRect) -> (x0: Double, y0: Double, x1: Double, y1: Double) {
        let pageHeight = Double(pageBounds.height)
        let originX = Double(pageBounds.minX)
        let originY = Double(pageBounds.minY)

        let x0 = Double(rect.minX) - originX
        let x1 = Double(rect.maxX) - originX
        let y0 = pageHeight - (Double(rect.maxY) - originY)
        let y1 = pageHeight - (Double(rect.minY) - originY)

        return (
            x0: min(x0, x1),
            y0: min(y0, y1),
            x1: max(x0, x1),
            y1: max(y0, y1)
        )
    }

    // MARK: - Vector Ruling Segment Extraction via CoreGraphics CGPDFOperatorTable

    // Shared by every page. Discarded paths still count toward the allocation budget.
    private final class GeometryBudget {
        var segmentsRemaining: Int
        var operationsRemaining: Int
        var exceeded = false

        init(segments: Int, operations: Int) {
            segmentsRemaining = segments
            operationsRemaining = operations
        }
    }

    private final class SegmentCollector {
        let pageBounds: CGRect
        let budget: GeometryBudget
        var ctmStack: [CGAffineTransform] = []
        var ctm: CGAffineTransform = .identity
        var currentPoint: CGPoint?
        var subpathStart: CGPoint?
        var pendingSegments: [GeoSegment] = []
        var segments: [GeoSegment] = []

        init(pageBounds: CGRect, budget: GeometryBudget) {
            self.pageBounds = pageBounds
            self.budget = budget
        }

        // Count all registered callbacks, including malformed operators and graphics state changes.
        static func handle(
            _ scanner: CGPDFScannerRef,
            _ info: UnsafeMutableRawPointer?,
            _ operation: (SegmentCollector) -> Void
        ) {
            guard let info else { return }
            let collector = Unmanaged<SegmentCollector>.fromOpaque(info).takeUnretainedValue()
            let budget = collector.budget
            guard !budget.exceeded else { return }
            guard budget.operationsRemaining > 0 else {
                budget.exceeded = true
                CGPDFScannerStop(scanner)
                return
            }
            budget.operationsRemaining -= 1
            operation(collector)
            if budget.exceeded {
                CGPDFScannerStop(scanner)
            }
        }

        func pushState() {
            ctmStack.append(ctm)
        }

        func popState() {
            if let last = ctmStack.popLast() {
                ctm = last
            }
        }

        func concat(_ t: CGAffineTransform) {
            ctm = t.concatenating(ctm)
        }

        func moveTo(_ p: CGPoint) {
            let transformed = p.applying(ctm)
            currentPoint = transformed
            subpathStart = transformed
        }

        func lineTo(_ p: CGPoint) {
            let transformed = p.applying(ctm)
            if let start = currentPoint {
                appendPending(from: start, to: transformed)
            }
            currentPoint = transformed
        }

        func closeSubpath() {
            if let start = currentPoint, let origin = subpathStart {
                appendPending(from: start, to: origin)
                currentPoint = origin
            }
        }

        func appendRect(_ rect: CGRect) {
            let p0 = CGPoint(x: rect.minX, y: rect.minY).applying(ctm)
            let p1 = CGPoint(x: rect.maxX, y: rect.minY).applying(ctm)
            let p2 = CGPoint(x: rect.maxX, y: rect.maxY).applying(ctm)
            let p3 = CGPoint(x: rect.minX, y: rect.maxY).applying(ctm)

            // Treat very thin filled/stroked bars as single ruling segments (common in PDF tables).
            let w = abs(p1.x - p0.x)
            let h = abs(p3.y - p0.y)
            if w <= 2.5 && h >= 8.0 {
                let midX = (p0.x + p1.x) / 2.0
                appendPending(from: CGPoint(x: midX, y: p0.y), to: CGPoint(x: midX, y: p3.y))
            } else if h <= 2.5 && w >= 8.0 {
                let midY = (p0.y + p3.y) / 2.0
                appendPending(from: CGPoint(x: p0.x, y: midY), to: CGPoint(x: p1.x, y: midY))
            } else {
                appendPending(from: p0, to: p1)
                appendPending(from: p1, to: p2)
                appendPending(from: p2, to: p3)
                appendPending(from: p3, to: p0)
            }
            currentPoint = p0
            subpathStart = p0
        }

        func commitPath() {
            segments.append(contentsOf: pendingSegments)
            pendingSegments.removeAll(keepingCapacity: true)
            currentPoint = nil
            subpathStart = nil
        }

        func discardPath() {
            pendingSegments.removeAll(keepingCapacity: true)
            currentPoint = nil
            subpathStart = nil
        }

        private func appendPending(from a: CGPoint, to b: CGPoint) {
            let pageH = Double(pageBounds.height)
            let originX = Double(pageBounds.minX)
            let originY = Double(pageBounds.minY)

            let x0 = Double(a.x) - originX
            let y0 = pageH - (Double(a.y) - originY)
            let x1 = Double(b.x) - originX
            let y1 = pageH - (Double(b.y) - originY)

            let dx = abs(x1 - x0)
            let dy = abs(y1 - y0)
            let isAxisAligned = (dx <= 1.2 && dy >= 4.0) || (dy <= 1.2 && dx >= 4.0)
            guard isAxisAligned else { return }
            guard budget.segmentsRemaining > 0 else {
                budget.exceeded = true
                return
            }
            budget.segmentsRemaining -= 1

            pendingSegments.append(
                GeoSegment(x0: x0, y0: y0, x1: x1, y1: y1).normalized()
            )
        }
    }

    private static func extractVectorSegments(
        from page: PDFPage, bounds: CGRect, budget: GeometryBudget
    ) -> [GeoSegment]? {
        guard let cgPage = page.pageRef,
              let table = CGPDFOperatorTableCreate() else {
            return []
        }

        defer { CGPDFOperatorTableRelease(table) }

        let collector = SegmentCollector(pageBounds: bounds, budget: budget)
        let info = Unmanaged.passUnretained(collector).toOpaque()

        CGPDFOperatorTableSetCallback(table, "q") { scanner, info in
            SegmentCollector.handle(scanner, info) { $0.pushState() }
        }
        CGPDFOperatorTableSetCallback(table, "Q") { scanner, info in
            SegmentCollector.handle(scanner, info) { $0.popState() }
        }
        CGPDFOperatorTableSetCallback(table, "cm") { scanner, info in
            SegmentCollector.handle(scanner, info) { collector in
                var f: CGPDFReal = 0
                var e: CGPDFReal = 0
                var d: CGPDFReal = 0
                var c: CGPDFReal = 0
                var b: CGPDFReal = 0
                var a: CGPDFReal = 0
                guard CGPDFScannerPopNumber(scanner, &f),
                      CGPDFScannerPopNumber(scanner, &e),
                      CGPDFScannerPopNumber(scanner, &d),
                      CGPDFScannerPopNumber(scanner, &c),
                      CGPDFScannerPopNumber(scanner, &b),
                      CGPDFScannerPopNumber(scanner, &a) else { return }
                let t = CGAffineTransform(a: a, b: b, c: c, d: d, tx: e, ty: f)
                collector.concat(t)
            }
        }
        CGPDFOperatorTableSetCallback(table, "m") { scanner, info in
            SegmentCollector.handle(scanner, info) { collector in
                var y: CGPDFReal = 0
                var x: CGPDFReal = 0
                guard CGPDFScannerPopNumber(scanner, &y),
                      CGPDFScannerPopNumber(scanner, &x) else { return }
                collector.moveTo(CGPoint(x: x, y: y))
            }
        }
        CGPDFOperatorTableSetCallback(table, "l") { scanner, info in
            SegmentCollector.handle(scanner, info) { collector in
                var y: CGPDFReal = 0
                var x: CGPDFReal = 0
                guard CGPDFScannerPopNumber(scanner, &y),
                      CGPDFScannerPopNumber(scanner, &x) else { return }
                collector.lineTo(CGPoint(x: x, y: y))
            }
        }
        CGPDFOperatorTableSetCallback(table, "h") { scanner, info in
            SegmentCollector.handle(scanner, info) { $0.closeSubpath() }
        }
        CGPDFOperatorTableSetCallback(table, "re") { scanner, info in
            SegmentCollector.handle(scanner, info) { collector in
                var h: CGPDFReal = 0
                var w: CGPDFReal = 0
                var y: CGPDFReal = 0
                var x: CGPDFReal = 0
                guard CGPDFScannerPopNumber(scanner, &h),
                      CGPDFScannerPopNumber(scanner, &w),
                      CGPDFScannerPopNumber(scanner, &y),
                      CGPDFScannerPopNumber(scanner, &x) else { return }
                collector.appendRect(CGRect(x: x, y: y, width: w, height: h))
            }
        }

        let commitOps = ["S", "s", "B", "B*", "b", "b*", "f", "F", "f*"]
        for op in commitOps {
            CGPDFOperatorTableSetCallback(table, op) { scanner, info in
                SegmentCollector.handle(scanner, info) { $0.commitPath() }
            }
        }
        CGPDFOperatorTableSetCallback(table, "n") { scanner, info in
            SegmentCollector.handle(scanner, info) { $0.discardPath() }
        }

        let stream = CGPDFContentStreamCreateWithPage(cgPage)
        let scanner = CGPDFScannerCreate(stream, table, info)
        defer {
            CGPDFScannerRelease(scanner)
            CGPDFContentStreamRelease(stream)
        }

        withExtendedLifetime(collector) {
            _ = CGPDFScannerScan(scanner)
        }
        return budget.exceeded ? nil : collector.segments
    }
}
