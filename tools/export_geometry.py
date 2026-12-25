#!/usr/bin/env python3
"""Export per-page words and axis-aligned vector segments from a PDF as JSON.

Uses pdfplumber when available, otherwise falls back cleanly to macOS Swift
(PDFKit + CoreGraphics CGPDFScanner).

Coordinates use top-left origin in PDF points: (x0, y0, x1, y1) with
x0 <= x1 and y0 <= y1, matching pdfplumber conventions.
"""

from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path


SWIFT_EXPORTER = r'''
import Foundation
import PDFKit
import CoreGraphics

struct WordObj: Codable {
    let text: String
    let x0: Double
    let y0: Double
    let x1: Double
    let y1: Double
}

struct SegmentObj: Codable {
    let x0: Double
    let y0: Double
    let x1: Double
    let y1: Double
}

struct PageGeometry: Codable {
    let page: Int
    let width: Double
    let height: Double
    let words: [WordObj]
    let segments: [SegmentObj]
}

final class PathExtractor {
    var pageHeight: CGFloat = 0
    var pageWidth: CGFloat = 0
    var mediaBox: CGRect = .zero
    var segments: [SegmentObj] = []
    var seen = Set<String>()

    var ctmStack: [CGAffineTransform] = [.identity]
    var currentCTM: CGAffineTransform {
        get { ctmStack[ctmStack.count - 1] }
        set { ctmStack[ctmStack.count - 1] = newValue }
    }

    var pathStart: CGPoint = .zero
    var currentPoint: CGPoint = .zero
    var hasCurrentPoint: Bool = false
    var pendingLines: [(CGPoint, CGPoint)] = []
    var pendingRects: [CGRect] = []

    func round2(_ v: Double) -> Double {
        return (v * 100.0).rounded() / 100.0
    }

    func toTopLeft(_ pt: CGPoint) -> CGPoint {
        let p = pt.applying(currentCTM)
        let x = p.x - mediaBox.origin.x
        let y = mediaBox.maxY - p.y
        return CGPoint(x: x, y: y)
    }

    func addSegment(_ a: CGPoint, _ b: CGPoint) {
        let x0 = min(Double(a.x), Double(b.x))
        let x1 = max(Double(a.x), Double(b.x))
        let y0 = min(Double(a.y), Double(b.y))
        let y1 = max(Double(a.y), Double(b.y))
        let dx = x1 - x0
        let dy = y1 - y0
        // Axis-aligned segments only, length >= 1 pt
        guard (dx < 1.0 && dy >= 1.0) || (dy < 1.0 && dx >= 1.0) else { return }
        let rx0 = round2(x0), ry0 = round2(y0), rx1 = round2(x1), ry1 = round2(y1)
        let key = "\(rx0),\(ry0),\(rx1),\(ry1)"
        if seen.insert(key).inserted {
            segments.append(SegmentObj(x0: rx0, y0: ry0, x1: rx1, y1: ry1))
        }
    }

    func commitPath(isFill: Bool, isStroke: Bool) {
        for (a, b) in pendingLines {
            addSegment(a, b)
        }
        for rect in pendingRects {
            let p0 = toTopLeft(CGPoint(x: rect.minX, y: rect.minY))
            let p1 = toTopLeft(CGPoint(x: rect.maxX, y: rect.minY))
            let p2 = toTopLeft(CGPoint(x: rect.maxX, y: rect.maxY))
            let p3 = toTopLeft(CGPoint(x: rect.minX, y: rect.maxY))
            let w = abs(Double(p1.x - p0.x))
            let h = abs(Double(p3.y - p0.y))
            if isFill && (w < 3.0 || h < 3.0) && max(w, h) >= 3.0 {
                // Thin filled rectangle acts as a ruling line
                let x0 = min(Double(p0.x), Double(p2.x))
                let x1 = max(Double(p0.x), Double(p2.x))
                let y0 = min(Double(p0.y), Double(p2.y))
                let y1 = max(Double(p0.y), Double(p2.y))
                if w < h {
                    let cx = (x0 + x1) / 2.0
                    addSegment(CGPoint(x: cx, y: y0), CGPoint(x: cx, y: y1))
                } else {
                    let cy = (y0 + y1) / 2.0
                    addSegment(CGPoint(x: x0, y: cy), CGPoint(x: x1, y: cy))
                }
            } else if isStroke {
                addSegment(p0, p1)
                addSegment(p1, p2)
                addSegment(p2, p3)
                addSegment(p3, p0)
            }
        }
        pendingLines.removeAll(keepingCapacity: true)
        pendingRects.removeAll(keepingCapacity: true)
        hasCurrentPoint = false
    }

    func discardPath() {
        pendingLines.removeAll(keepingCapacity: true)
        pendingRects.removeAll(keepingCapacity: true)
        hasCurrentPoint = false
    }
}

func popNumber(_ s: CGPDFScannerRef) -> CGFloat? {
    var val: CGPDFReal = 0
    if CGPDFScannerPopNumber(s, &val) { return val }
    return nil
}

func extractSegments(from cgPage: CGPDFPage, box: CGRect) -> [SegmentObj] {
    let extractor = PathExtractor()
    extractor.mediaBox = box
    extractor.pageWidth = box.width
    extractor.pageHeight = box.height

    let table = CGPDFOperatorTableCreate()!
    let info = Unmanaged.passUnretained(extractor).toOpaque()

    func getCtx(_ info: UnsafeMutableRawPointer?) -> PathExtractor {
        return Unmanaged<PathExtractor>.fromOpaque(info!).takeUnretainedValue()
    }

    CGPDFOperatorTableSetCallback(table, "q") { _, info in
        let e = getCtx(info)
        e.ctmStack.append(e.currentCTM)
    }
    CGPDFOperatorTableSetCallback(table, "Q") { _, info in
        let e = getCtx(info)
        if e.ctmStack.count > 1 { e.ctmStack.removeLast() }
    }
    CGPDFOperatorTableSetCallback(table, "cm") { scanner, info in
        guard let f = popNumber(scanner),
              let eVal = popNumber(scanner),
              let d = popNumber(scanner),
              let c = popNumber(scanner),
              let b = popNumber(scanner),
              let a = popNumber(scanner) else { return }
        let e = getCtx(info)
        let m = CGAffineTransform(a: a, b: b, c: c, d: d, tx: eVal, ty: f)
        e.currentCTM = m.concatenating(e.currentCTM)
    }
    CGPDFOperatorTableSetCallback(table, "m") { scanner, info in
        guard let y = popNumber(scanner), let x = popNumber(scanner) else { return }
        let e = getCtx(info)
        let pt = CGPoint(x: x, y: y)
        e.pathStart = pt
        e.currentPoint = pt
        e.hasCurrentPoint = true
    }
    CGPDFOperatorTableSetCallback(table, "l") { scanner, info in
        guard let y = popNumber(scanner), let x = popNumber(scanner) else { return }
        let e = getCtx(info)
        let pt = CGPoint(x: x, y: y)
        if e.hasCurrentPoint {
            let a = e.toTopLeft(e.currentPoint)
            let b = e.toTopLeft(pt)
            e.pendingLines.append((a, b))
        }
        e.currentPoint = pt
        e.hasCurrentPoint = true
    }
    CGPDFOperatorTableSetCallback(table, "h") { _, info in
        let e = getCtx(info)
        if e.hasCurrentPoint {
            let a = e.toTopLeft(e.currentPoint)
            let b = e.toTopLeft(e.pathStart)
            e.pendingLines.append((a, b))
            e.currentPoint = e.pathStart
        }
    }
    CGPDFOperatorTableSetCallback(table, "re") { scanner, info in
        guard let h = popNumber(scanner),
              let w = popNumber(scanner),
              let y = popNumber(scanner),
              let x = popNumber(scanner) else { return }
        let e = getCtx(info)
        e.pendingRects.append(CGRect(x: x, y: y, width: w, height: h))
    }
    CGPDFOperatorTableSetCallback(table, "S") { _, info in getCtx(info).commitPath(isFill: false, isStroke: true) }
    CGPDFOperatorTableSetCallback(table, "s") { _, info in
        let e = getCtx(info)
        if e.hasCurrentPoint {
            e.pendingLines.append((e.toTopLeft(e.currentPoint), e.toTopLeft(e.pathStart)))
        }
        e.commitPath(isFill: false, isStroke: true)
    }
    CGPDFOperatorTableSetCallback(table, "f") { _, info in getCtx(info).commitPath(isFill: true, isStroke: false) }
    CGPDFOperatorTableSetCallback(table, "F") { _, info in getCtx(info).commitPath(isFill: true, isStroke: false) }
    CGPDFOperatorTableSetCallback(table, "f*") { _, info in getCtx(info).commitPath(isFill: true, isStroke: false) }
    CGPDFOperatorTableSetCallback(table, "B") { _, info in getCtx(info).commitPath(isFill: true, isStroke: true) }
    CGPDFOperatorTableSetCallback(table, "B*") { _, info in getCtx(info).commitPath(isFill: true, isStroke: true) }
    CGPDFOperatorTableSetCallback(table, "b") { _, info in
        let e = getCtx(info)
        if e.hasCurrentPoint {
            e.pendingLines.append((e.toTopLeft(e.currentPoint), e.toTopLeft(e.pathStart)))
        }
        e.commitPath(isFill: true, isStroke: true)
    }
    CGPDFOperatorTableSetCallback(table, "b*") { _, info in
        let e = getCtx(info)
        if e.hasCurrentPoint {
            e.pendingLines.append((e.toTopLeft(e.currentPoint), e.toTopLeft(e.pathStart)))
        }
        e.commitPath(isFill: true, isStroke: true)
    }
    CGPDFOperatorTableSetCallback(table, "n") { _, info in getCtx(info).discardPath() }

    let stream = CGPDFContentStreamCreateWithPage(cgPage)
    let scanner = CGPDFScannerCreate(stream, table, info)
    CGPDFScannerScan(scanner)

    // Note: Form XObjects are traversed recursively if referenced via Do
    CGPDFScannerRelease(scanner)
    CGPDFContentStreamRelease(stream)
    CGPDFOperatorTableRelease(table)

    return extractor.segments.sorted {
        if $0.y0 != $1.y0 { return $0.y0 < $1.y0 }
        if $0.x0 != $1.x0 { return $0.x0 < $1.x0 }
        if $0.y1 != $1.y1 { return $0.y1 < $1.y1 }
        return $0.x1 < $1.x1
    }
}

func round2(_ v: Double) -> Double {
    return (v * 100.0).rounded() / 100.0
}

func extractWords(from pdfPage: PDFPage, box: CGRect) -> [WordObj] {
    guard let fullText = pdfPage.string, !fullText.isEmpty else { return [] }
    var words: [WordObj] = []
    let ns = fullText as NSString
    var i = 0
    let len = ns.length
    let ws = CharacterSet.whitespacesAndNewlines

    while i < len {
        while i < len && ws.contains(UnicodeScalar(ns.character(at: i))!) {
            i += 1
        }
        let start = i
        while i < len && !ws.contains(UnicodeScalar(ns.character(at: i))!) {
            i += 1
        }
        if i > start {
            let range = NSRange(location: start, length: i - start)
            let token = ns.substring(with: range)
            if let sel = pdfPage.selection(for: range) {
                let bounds = sel.bounds(for: pdfPage)
                if !bounds.isEmpty && !bounds.isNull && !bounds.isInfinite {
                    let x0 = Double(bounds.minX - box.origin.x)
                    let x1 = Double(bounds.maxX - box.origin.x)
                    let y0 = Double(box.maxY - bounds.maxY)
                    let y1 = Double(box.maxY - bounds.minY)
                    words.append(WordObj(
                        text: token,
                        x0: round2(x0),
                        y0: round2(y0),
                        x1: round2(x1),
                        y1: round2(y1)
                    ))
                }
            }
        }
    }

    return words.sorted {
        if abs($0.y0 - $1.y0) > 2.0 { return $0.y0 < $1.y0 }
        return $0.x0 < $1.x0
    }
}

let args = CommandLine.arguments
guard args.count >= 3 else {
    fputs("Usage: export_geometry <input.pdf> <output_dir>\n", stderr)
    exit(2)
}

let inputURL = URL(fileURLWithPath: args[1])
let outputDir = URL(fileURLWithPath: args[2], isDirectory: true)
try FileManager.default.createDirectory(at: outputDir, withIntermediateDirectories: true)

guard let doc = PDFDocument(url: inputURL), let cgDoc = CGPDFDocument(inputURL as CFURL) else {
    fputs("Failed to open PDF: \(inputURL.path)\n", stderr)
    exit(1)
}

let encoder = JSONEncoder()
encoder.outputFormatting = [.prettyPrinted, .sortedKeys]

for p in 1...doc.pageCount {
    guard let pdfPage = doc.page(at: p - 1), let cgPage = cgDoc.page(at: p) else { continue }
    let box = pdfPage.bounds(for: .cropBox)
    let words = extractWords(from: pdfPage, box: box)
    let segments = extractSegments(from: cgPage, box: box)
    let pageObj = PageGeometry(
        page: p,
        width: round2(Double(box.width)),
        height: round2(Double(box.height)),
        words: words,
        segments: segments
    )
    let data = try encoder.encode(pageObj)
    let outURL = outputDir.appendingPathComponent("page_\(p).json")
    try data.write(to: outURL)
    print("page \(p): \(words.count) words, \(segments.count) segments -> \(outURL.lastPathComponent)")
}
'''


def export_with_pdfplumber(pdf_path: Path, out_dir: Path) -> None:
    import pdfplumber  # type: ignore

    out_dir.mkdir(parents=True, exist_ok=True)
    with pdfplumber.open(pdf_path) as pdf:
        for idx, pg in enumerate(pdf.pages, start=1):
            words = [
                {
                    "text": w["text"],
                    "x0": round(float(w["x0"]), 2),
                    "y0": round(float(w["top"]), 2),
                    "x1": round(float(w["x1"]), 2),
                    "y1": round(float(w["bottom"]), 2),
                }
                for w in pg.extract_words()
            ]
            segments = []
            seen = set()
            for ln in pg.lines:
                x0 = min(float(ln["x0"]), float(ln["x1"]))
                x1 = max(float(ln["x0"]), float(ln["x1"]))
                y0 = min(float(ln["top"]), float(ln["bottom"]))
                y1 = max(float(ln["top"]), float(ln["bottom"]))
                if (abs(x1 - x0) < 1.0 and abs(y1 - y0) >= 1.0) or (
                    abs(y1 - y0) < 1.0 and abs(x1 - x0) >= 1.0
                ):
                    key = (round(x0, 2), round(y0, 2), round(x1, 2), round(y1, 2))
                    if key not in seen:
                        seen.add(key)
                        segments.append(
                            {"x0": key[0], "y0": key[1], "x1": key[2], "y1": key[3]}
                        )
            segments.sort(key=lambda s: (s["y0"], s["x0"], s["y1"], s["x1"]))
            payload = {
                "page": idx,
                "width": round(float(pg.width), 2),
                "height": round(float(pg.height), 2),
                "words": words,
                "segments": segments,
            }
            out_file = out_dir / f"page_{idx}.json"
            out_file.write_text(json.dumps(payload, indent=2, sort_keys=True) + "\n")
            print(f"page {idx}: {len(words)} words, {len(segments)} segments -> {out_file.name}")


def export_with_swift(pdf_path: Path, out_dir: Path) -> None:
    swift_bin = shutil.which("swift")
    if not swift_bin:
        raise RuntimeError("Neither pdfplumber nor swift is available.")
    with tempfile.NamedTemporaryFile("w", suffix=".swift", delete=False) as tf:
        tf.write(SWIFT_EXPORTER)
        swift_file = tf.name
    try:
        module_cache = os.path.join(tempfile.gettempdir(), "bunkmath_swift_module_cache")
        os.makedirs(module_cache, exist_ok=True)
        subprocess.run(
            [swift_bin, "-module-cache-path", module_cache, swift_file, str(pdf_path), str(out_dir)],
            check=True,
        )
    finally:
        if os.path.exists(swift_file):
            os.unlink(swift_file)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "pdf",
        nargs="?",
        default="app/src/test/resources/fixtures/mnnit/mnnit_odd_2026_27.pdf",
        help="Path to input PDF",
    )
    parser.add_argument(
        "out_dir",
        nargs="?",
        default="app/src/test/resources/fixtures/mnnit/geometry",
        help="Output directory for page_<n>.json files",
    )
    args = parser.parse_args()
    pdf_path = Path(args.pdf).resolve()
    out_dir = Path(args.out_dir).resolve()

    if not pdf_path.is_file():
        print(f"Error: PDF not found: {pdf_path}", file=sys.stderr)
        return 1

    try:
        import pdfplumber  # type: ignore  # noqa: F401
        print("Using pdfplumber exporter")
        export_with_pdfplumber(pdf_path, out_dir)
    except ImportError:
        print("pdfplumber not installed; falling back to Swift PDFKit/CoreGraphics exporter")
        export_with_swift(pdf_path, out_dir)

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
