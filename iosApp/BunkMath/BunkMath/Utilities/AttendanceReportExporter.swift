import BunkMathShared
import Foundation
import UIKit

/// Renders crisp, high-contrast monochrome attendance reports (`PDF` and `PNG`) from
/// `:shared`'s `AttendanceReportData` into `temporaryDirectory/reports/`.
nonisolated enum AttendanceReportExporter {
    static let reportsFolderName = "reports"

    static func reportsDirectory(fileManager: FileManager = .default) -> URL {
        fileManager.temporaryDirectory.appendingPathComponent(reportsFolderName, isDirectory: true)
    }

    /// Removes stale exported report files from `temporaryDirectory/reports/`.
    /// By default removes all files present on launch (`maxAge == 0`).
    @discardableResult
    static func cleanupStaleReports(
        directory: URL? = nil,
        maxAge: TimeInterval = 0,
        now: Date = .now,
        fileManager: FileManager = .default
    ) -> Int {
        let dir = directory ?? reportsDirectory(fileManager: fileManager)
        guard fileManager.fileExists(atPath: dir.path),
              let contents = try? fileManager.contentsOfDirectory(
                  at: dir,
                  includingPropertiesForKeys: [.contentModificationDateKey],
                  options: [.skipsHiddenFiles]
              ) else {
            return 0
        }

        var removed = 0
        for fileURL in contents {
            if maxAge > 0,
               let values = try? fileURL.resourceValues(forKeys: [.contentModificationDateKey]),
               let modified = values.contentModificationDate,
               now.timeIntervalSince(modified) < maxAge {
                continue
            }
            if (try? fileManager.removeItem(at: fileURL)) != nil {
                removed += 1
            }
        }
        return removed
    }

    /// Generates a monochrome PDF report and returns the local file URL.
    static func generatePDF(
        report: AttendanceReportData,
        directory: URL? = nil,
        fileManager: FileManager = .default
    ) throws -> URL {
        let dir = directory ?? reportsDirectory(fileManager: fileManager)
        try fileManager.createDirectory(at: dir, withIntermediateDirectories: true)

        let filename = sanitizedFilename(base: "BunkMath-Report-\(report.semesterName)", ext: "pdf")
        let outputURL = dir.appendingPathComponent(filename, isDirectory: false)

        let pageRect = CGRect(x: 0, y: 0, width: 595, height: 842) // A4 at 72 dpi
        let margin: CGFloat = 44
        let contentWidth = pageRect.width - margin * 2
        let rowHeight: CGFloat = 32
        let bottomLimit = pageRect.height - 64

        let renderer = UIGraphicsPDFRenderer(bounds: pageRect)
        let data = renderer.pdfData { pdfContext in
            pdfContext.beginPage()
            var y = drawHeaderAndHero(in: pdfContext.cgContext, pageWidth: pageRect.width, margin: margin, contentWidth: contentWidth, report: report)
            y = drawTableHeader(in: pdfContext.cgContext, margin: margin, contentWidth: contentWidth, y: y)

            if report.rows.isEmpty {
                drawEmptyMessage(margin: margin, contentWidth: contentWidth, y: y + 16)
            } else {
                for (index, row) in report.rows.enumerated() {
                    if y + rowHeight > bottomLimit {
                        drawFooter(pageRect: pageRect, margin: margin, contentWidth: contentWidth)
                        pdfContext.beginPage()
                        y = margin
                        y = drawTableHeader(in: pdfContext.cgContext, margin: margin, contentWidth: contentWidth, y: y)
                    }
                    drawRow(
                        in: pdfContext.cgContext,
                        margin: margin,
                        contentWidth: contentWidth,
                        y: y,
                        height: rowHeight,
                        row: row,
                        striped: index.isMultiple(of: 2)
                    )
                    y += rowHeight
                }
            }

            drawFooter(pageRect: pageRect, margin: margin, contentWidth: contentWidth)
        }

        try data.write(to: outputURL, options: .atomic)
        return outputURL
    }

    /// Generates a crisp monochrome PNG report image and returns the local file URL.
    static func generatePNG(
        report: AttendanceReportData,
        directory: URL? = nil,
        fileManager: FileManager = .default
    ) throws -> URL {
        let dir = directory ?? reportsDirectory(fileManager: fileManager)
        try fileManager.createDirectory(at: dir, withIntermediateDirectories: true)

        let filename = sanitizedFilename(base: "BunkMath-Report-\(report.semesterName)", ext: "png")
        let outputURL = dir.appendingPathComponent(filename, isDirectory: false)

        let width: CGFloat = 680
        let margin: CGFloat = 44
        let contentWidth = width - margin * 2
        let rowHeight: CGFloat = 34
        let headerAndHeroHeight: CGFloat = 216
        let tableHeaderHeight: CGFloat = 30
        let bodyHeight = report.rows.isEmpty ? 72 : CGFloat(report.rows.count) * rowHeight
        let footerHeight: CGFloat = 64
        let totalHeight = headerAndHeroHeight + tableHeaderHeight + bodyHeight + footerHeight

        let format = UIGraphicsImageRendererFormat()
        format.scale = 2.0
        format.opaque = true

        let renderer = UIGraphicsImageRenderer(size: CGSize(width: width, height: totalHeight), format: format)
        let image = renderer.image { imageContext in
            let cg = imageContext.cgContext
            UIColor.white.setFill()
            cg.fill(CGRect(x: 0, y: 0, width: width, height: totalHeight))

            var y = drawHeaderAndHero(in: cg, pageWidth: width, margin: margin, contentWidth: contentWidth, report: report)
            y = drawTableHeader(in: cg, margin: margin, contentWidth: contentWidth, y: y)

            if report.rows.isEmpty {
                drawEmptyMessage(margin: margin, contentWidth: contentWidth, y: y + 16)
            } else {
                for (index, row) in report.rows.enumerated() {
                    drawRow(
                        in: cg,
                        margin: margin,
                        contentWidth: contentWidth,
                        y: y,
                        height: rowHeight,
                        row: row,
                        striped: index.isMultiple(of: 2)
                    )
                    y += rowHeight
                }
            }

            drawFooter(pageRect: CGRect(x: 0, y: 0, width: width, height: totalHeight), margin: margin, contentWidth: contentWidth)
        }

        guard let pngData = image.pngData() else {
            throw CocoaError(.fileWriteUnknown)
        }
        try pngData.write(to: outputURL, options: .atomic)
        return outputURL
    }

    // MARK: - Monochrome Drawing Primitives

    private static let ink = UIColor(red: 0x11 / 255.0, green: 0x12 / 255.0, blue: 0x15 / 255.0, alpha: 1.0)
    private static let muted = UIColor(red: 0x55 / 255.0, green: 0x55 / 255.0, blue: 0x5A / 255.0, alpha: 1.0)
    private static let hairline = UIColor(red: 0xDD / 255.0, green: 0xDD / 255.0, blue: 0xE0 / 255.0, alpha: 1.0)
    private static let stripe = UIColor(red: 0xF5 / 255.0, green: 0xF5 / 255.0, blue: 0xF6 / 255.0, alpha: 1.0)

    private static func drawHeaderAndHero(
        in context: CGContext,
        pageWidth: CGFloat,
        margin: CGFloat,
        contentWidth: CGFloat,
        report: AttendanceReportData
    ) -> CGFloat {
        var y: CGFloat = 44

        let brandAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: 11, weight: .semibold),
            .foregroundColor: muted,
            .kern: 1.6,
        ]
        ("BUNKMATH • ATTENDANCE REPORT" as NSString).draw(at: CGPoint(x: margin, y: y), withAttributes: brandAttrs)

        let dateAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.monospacedDigitSystemFont(ofSize: 11, weight: .regular),
            .foregroundColor: muted,
        ]
        let dateStr = report.generatedDateLabel as NSString
        let dateWidth = dateStr.size(withAttributes: dateAttrs).width
        dateStr.draw(at: CGPoint(x: pageWidth - margin - dateWidth, y: y), withAttributes: dateAttrs)

        y += 22
        let titleAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: 22, weight: .bold),
            .foregroundColor: ink,
        ]
        (report.semesterName as NSString).draw(at: CGPoint(x: margin, y: y), withAttributes: titleAttrs)

        y += 38
        let heroRect = CGRect(x: margin, y: y, width: contentWidth, height: 82)
        let heroPath = UIBezierPath(roundedRect: heroRect, cornerRadius: 10)
        stripe.setFill()
        heroPath.fill()
        ink.setStroke()
        heroPath.lineWidth = 1.0
        heroPath.stroke()

        let overallPercentAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.monospacedDigitSystemFont(ofSize: 34, weight: .bold),
            .foregroundColor: ink,
        ]
        (report.overallPercentageLabel as NSString).draw(at: CGPoint(x: margin + 20, y: y + 18), withAttributes: overallPercentAttrs)

        let heroLabelAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: 10, weight: .semibold),
            .foregroundColor: muted,
            .kern: 1.0,
        ]
        ("OVERALL ATTENDANCE" as NSString).draw(at: CGPoint(x: margin + 20, y: y + 58), withAttributes: heroLabelAttrs)

        let rightMetricsX = margin + contentWidth - 190
        let metricValueAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.monospacedDigitSystemFont(ofSize: 15, weight: .semibold),
            .foregroundColor: ink,
        ]
        let metricLabelAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: 10, weight: .medium),
            .foregroundColor: muted,
        ]
        ("ATTENDED / HELD" as NSString).draw(at: CGPoint(x: rightMetricsX, y: y + 18), withAttributes: metricLabelAttrs)
        (report.overallAttendedOverTotal as NSString).draw(at: CGPoint(x: rightMetricsX, y: y + 32), withAttributes: metricValueAttrs)

        ("TARGET" as NSString).draw(at: CGPoint(x: rightMetricsX + 118, y: y + 18), withAttributes: metricLabelAttrs)
        (report.targetPercentLabel as NSString).draw(at: CGPoint(x: rightMetricsX + 118, y: y + 32), withAttributes: metricValueAttrs)

        // Subtle divider line beneath hero
        context.setStrokeColor(hairline.cgColor)
        context.setLineWidth(1.0)
        return y + 104
    }

    private static func drawTableHeader(
        in context: CGContext,
        margin: CGFloat,
        contentWidth: CGFloat,
        y: CGFloat
    ) -> CGFloat {
        let attrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: 10, weight: .semibold),
            .foregroundColor: muted,
            .kern: 0.8,
        ]
        let colCode = margin + 8
        let colName = margin + 84
        let colRatio = margin + contentWidth - 190
        let colPercent = margin + contentWidth - 118
        let colStatus = margin + contentWidth - 58

        ("CODE" as NSString).draw(at: CGPoint(x: colCode, y: y + 6), withAttributes: attrs)
        ("SUBJECT" as NSString).draw(at: CGPoint(x: colName, y: y + 6), withAttributes: attrs)
        ("ATT / TOT" as NSString).draw(at: CGPoint(x: colRatio, y: y + 6), withAttributes: attrs)
        ("%" as NSString).draw(at: CGPoint(x: colPercent, y: y + 6), withAttributes: attrs)
        ("STATUS" as NSString).draw(at: CGPoint(x: colStatus, y: y + 6), withAttributes: attrs)

        context.setStrokeColor(ink.cgColor)
        context.setLineWidth(1.0)
        context.move(to: CGPoint(x: margin, y: y + 26))
        context.addLine(to: CGPoint(x: margin + contentWidth, y: y + 26))
        context.strokePath()
        return y + 28
    }

    private static func drawRow(
        in context: CGContext,
        margin: CGFloat,
        contentWidth: CGFloat,
        y: CGFloat,
        height: CGFloat,
        row: AttendanceReportRow,
        striped: Bool
    ) {
        if striped {
            stripe.setFill()
            context.fill(CGRect(x: margin, y: y, width: contentWidth, height: height))
        }

        let codeAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.monospacedSystemFont(ofSize: 11, weight: .medium),
            .foregroundColor: muted,
        ]
        let nameAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: 12, weight: .medium),
            .foregroundColor: ink,
        ]
        let numAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.monospacedDigitSystemFont(ofSize: 12, weight: .medium),
            .foregroundColor: ink,
        ]
        let textY = y + (height - 15) / 2

        let colCode = margin + 8
        let colName = margin + 84
        let colRatio = margin + contentWidth - 190
        let colPercent = margin + contentWidth - 118
        let colStatus = margin + contentWidth - 62

        (row.code as NSString).draw(
            in: CGRect(x: colCode, y: textY, width: 70, height: 18),
            withAttributes: codeAttrs
        )
        let nameWidth = max(100, colRatio - colName - 8)
        let paragraph = NSMutableParagraphStyle()
        paragraph.lineBreakMode = .byTruncatingTail
        var truncatedAttrs = nameAttrs
        truncatedAttrs[.paragraphStyle] = paragraph
        (row.name as NSString).draw(
            in: CGRect(x: colName, y: textY, width: nameWidth, height: 18),
            withAttributes: truncatedAttrs
        )
        (row.attendedOverTotal as NSString).draw(at: CGPoint(x: colRatio, y: textY), withAttributes: numAttrs)
        (row.percentageLabel as NSString).draw(at: CGPoint(x: colPercent, y: textY), withAttributes: numAttrs)

        let badgeRect = CGRect(x: colStatus, y: y + (height - 18) / 2, width: 52, height: 18)
        let badgePath = UIBezierPath(roundedRect: badgeRect, cornerRadius: 9)
        if row.isOnTrack {
            UIColor.white.setFill()
            badgePath.fill()
            ink.setStroke()
            badgePath.lineWidth = 0.9
            badgePath.stroke()
        } else {
            ink.setFill()
            badgePath.fill()
        }
        let badgeAttrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: 10, weight: .semibold),
            .foregroundColor: row.isOnTrack ? ink : UIColor.white,
        ]
        let label = row.statusLabel as NSString
        let labelSize = label.size(withAttributes: badgeAttrs)
        label.draw(
            at: CGPoint(
                x: badgeRect.midX - labelSize.width / 2,
                y: badgeRect.midY - labelSize.height / 2
            ),
            withAttributes: badgeAttrs
        )

        context.setStrokeColor(hairline.cgColor)
        context.setLineWidth(0.5)
        context.move(to: CGPoint(x: margin, y: y + height))
        context.addLine(to: CGPoint(x: margin + contentWidth, y: y + height))
        context.strokePath()
    }

    private static func drawEmptyMessage(margin: CGFloat, contentWidth: CGFloat, y: CGFloat) {
        let attrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: 13, weight: .regular),
            .foregroundColor: muted,
        ]
        ("No active subjects logged for this semester yet." as NSString).draw(
            in: CGRect(x: margin + 8, y: y, width: contentWidth - 16, height: 24),
            withAttributes: attrs
        )
    }

    private static func drawFooter(pageRect: CGRect, margin: CGFloat, contentWidth: CGFloat) {
        let attrs: [NSAttributedString.Key: Any] = [
            .font: UIFont.systemFont(ofSize: 9.5, weight: .regular),
            .foregroundColor: muted,
        ]
        let version = (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String) ?? "1.0.0"
        let footer = "Generated offline by BunkMath iOS v\(version) • Powered by BunkMathShared" as NSString
        footer.draw(at: CGPoint(x: margin, y: pageRect.height - 38), withAttributes: attrs)
        let right = "Monochrome Summary" as NSString
        let rightWidth = right.size(withAttributes: attrs).width
        right.draw(at: CGPoint(x: margin + contentWidth - rightWidth, y: pageRect.height - 38), withAttributes: attrs)
    }

    private static func sanitizedFilename(base: String, ext: String) -> String {
        let allowed = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-_"))
        let cleaned = base.unicodeScalars.map { scalar -> Character in
            allowed.contains(scalar) ? Character(scalar) : "-"
        }
        let stem = String(cleaned).trimmingCharacters(in: CharacterSet(charactersIn: "-"))
        let safeStem = stem.isEmpty ? "BunkMath-Report" : stem
        return "\(safeStem)-\(Int64(Date().timeIntervalSince1970 * 1_000)).\(ext)"
    }
}
