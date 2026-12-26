#!/usr/bin/env python3
"""Render MNNIT timetable PDF pages (1, 3, 5, 6) to crisp grayscale PNGs at 150 & 200 dpi
and generate deterministic degraded variants (Gaussian blur, JPEG q60, 2-deg rotation,
perspective warp + uneven lighting) for Phase 7 tests.

Uses macOS Swift (PDFKit + CoreGraphics + CoreImage) with zero external Python packages.
Never writes into production app/src/main/assets/.
"""

from __future__ import annotations

import argparse
import subprocess
import sys
import tempfile
from pathlib import Path

SWIFT_RENDERER = r'''
import Foundation
import PDFKit
import CoreGraphics
import CoreImage
import ImageIO
import UniformTypeIdentifiers

let args = CommandLine.arguments
guard args.count >= 3 else {
    fputs("Usage: render_fixtures <pdfPath> <outDir>\n", stderr)
    exit(2)
}

let pdfURL = URL(fileURLWithPath: args[1])
let outDir = URL(fileURLWithPath: args[2], isDirectory: true)
try FileManager.default.createDirectory(at: outDir, withIntermediateDirectories: true)

guard let doc = PDFDocument(url: pdfURL) else {
    fputs("Failed to open PDF: \(pdfURL.path)\n", stderr)
    exit(1)
}

let ciContext = CIContext(options: [.workingColorSpace: CGColorSpaceCreateDeviceRGB()])
let graySpace = CGColorSpaceCreateDeviceGray()
let rgbSpace = CGColorSpaceCreateDeviceRGB()
let maxRenderEdge = 4096
// Cap each RGBA bitmap at 32 MiB; the derived fixtures can need additional buffers.
let maxRenderPixels = 8 * 1024 * 1024

func writePNG(_ image: CGImage, to url: URL) throws {
    // Convert to 8-bit grayscale PNG to keep test fixtures lean and faithful to luma pipeline.
    let w = image.width
    let h = image.height
    guard let ctx = CGContext(
        data: nil,
        width: w,
        height: h,
        bitsPerComponent: 8,
        bytesPerRow: w,
        space: graySpace,
        bitmapInfo: CGImageAlphaInfo.none.rawValue
    ) else {
        throw NSError(domain: "render", code: 1)
    }
    ctx.setFillColor(gray: 1.0, alpha: 1.0)
    ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))
    ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
    guard let grayImg = ctx.makeImage(),
          let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil) else {
        throw NSError(domain: "render", code: 2)
    }
    CGImageDestinationAddImage(dest, grayImg, nil)
    if !CGImageDestinationFinalize(dest) {
        throw NSError(domain: "render", code: 3)
    }
}

func renderPage(_ pageIndexZeroBased: Int, dpi: CGFloat) -> CGImage? {
    guard let page = doc.page(at: pageIndexZeroBased) else { return nil }
    let mediaBox = page.bounds(for: .mediaBox)
    let scale = dpi / 72.0
    let width = (mediaBox.width * scale).rounded()
    let height = (mediaBox.height * scale).rounded()
    guard width.isFinite, height.isFinite,
          width >= 1, height >= 1,
          width <= CGFloat(maxRenderEdge), height <= CGFloat(maxRenderEdge) else {
        fputs("Page \(pageIndexZeroBased + 1) at \(dpi) dpi has invalid or oversized bitmap dimensions (\(width) × \(height); maximum edge \(maxRenderEdge) pixels).\n", stderr)
        exit(1)
    }
    let w = Int(width)
    let h = Int(height)
    guard w <= maxRenderPixels / h else {
        fputs("Page \(pageIndexZeroBased + 1) at \(dpi) dpi exceeds the \(maxRenderPixels) pixel limit (\(w) × \(h)).\n", stderr)
        exit(1)
    }
    guard let ctx = CGContext(
        data: nil,
        width: w,
        height: h,
        bitsPerComponent: 8,
        bytesPerRow: w * 4,
        space: rgbSpace,
        bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
    ) else { return nil }
    ctx.setFillColor(red: 1, green: 1, blue: 1, alpha: 1)
    ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))
    ctx.scaleBy(x: scale, y: scale)
    ctx.translateBy(x: -mediaBox.origin.x, y: -mediaBox.origin.y)
    ctx.setAllowsAntialiasing(true)
    ctx.setShouldAntialias(true)
    page.draw(with: .mediaBox, to: ctx)
    return ctx.makeImage()
}

func jpegRecompress(_ cg: CGImage, quality: CGFloat) -> CGImage? {
    let data = NSMutableData()
    guard let dest = CGImageDestinationCreateWithData(data, UTType.jpeg.identifier as CFString, 1, nil) else {
        return nil
    }
    CGImageDestinationAddImage(dest, cg, [kCGImageDestinationLossyCompressionQuality: quality] as CFDictionary)
    guard CGImageDestinationFinalize(dest),
          let src = CGImageSourceCreateWithData(data, nil) else {
        return nil
    }
    return CGImageSourceCreateImageAtIndex(src, 0, nil)
}

func readGrayPixels(_ cg: CGImage) -> (Int, Int, [UInt8])? {
    let w = cg.width
    let h = cg.height
    var buf = [UInt8](repeating: 255, count: w * h)
    let ok = buf.withUnsafeMutableBytes { raw -> Bool in
        guard let ctx = CGContext(
            data: raw.baseAddress,
            width: w,
            height: h,
            bitsPerComponent: 8,
            bytesPerRow: w,
            space: graySpace,
            bitmapInfo: CGImageAlphaInfo.none.rawValue
        ) else { return false }
        ctx.setFillColor(gray: 1.0, alpha: 1.0)
        ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))
        ctx.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
        return true
    }
    return ok ? (w, h, buf) : nil
}

func makeGrayCGImage(w: Int, h: Int, pixels: [UInt8]) -> CGImage? {
    var copy = pixels
    guard let data = CFDataCreate(nil, &copy, copy.count),
          let provider = CGDataProvider(data: data) else { return nil }
    return CGImage(
        width: w,
        height: h,
        bitsPerComponent: 8,
        bitsPerPixel: 8,
        bytesPerRow: w,
        space: graySpace,
        bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.none.rawValue),
        provider: provider,
        decode: nil,
        shouldInterpolate: true,
        intent: .defaultIntent
    )
}

func gaussianBlur(_ cg: CGImage, radius: CGFloat) -> CGImage? {
    guard let (w, h, src) = readGrayPixels(cg) else { return nil }
    let r = max(1, Int(radius.rounded()))
    // 3-pass separable box blur closely approximates Gaussian blur of sigma ~ radius.
    var cur = src
    var tmp = [UInt8](repeating: 255, count: w * h)
    var out = [UInt8](repeating: 255, count: w * h)
    for _ in 0..<3 {
        // Horizontal pass with sliding window
        for y in 0..<h {
            let row = y * w
            var sum = 0
            for dx in -r...r {
                let xx = min(max(dx, 0), w - 1)
                sum += Int(cur[row + xx])
            }
            let win = 2 * r + 1
            for x in 0..<w {
                tmp[row + x] = UInt8(sum / win)
                let remX = min(max(x - r, 0), w - 1)
                let addX = min(max(x + r + 1, 0), w - 1)
                sum += Int(cur[row + addX]) - Int(cur[row + remX])
            }
        }
        // Vertical pass with sliding window
        for x in 0..<w {
            var sum = 0
            for dy in -r...r {
                let yy = min(max(dy, 0), h - 1)
                sum += Int(tmp[yy * w + x])
            }
            let win = 2 * r + 1
            for y in 0..<h {
                out[y * w + x] = UInt8(sum / win)
                let remY = min(max(y - r, 0), h - 1)
                let addY = min(max(y + r + 1, 0), h - 1)
                sum += Int(tmp[addY * w + x]) - Int(tmp[remY * w + x])
            }
        }
        cur = out
    }
    return makeGrayCGImage(w: w, h: h, pixels: cur)
}

func rotateImage(_ cg: CGImage, degrees: CGFloat) -> CGImage? {
    let w = CGFloat(cg.width)
    let h = CGFloat(cg.height)
    let rad = degrees * .pi / 180.0
    guard let ctx = CGContext(
        data: nil,
        width: cg.width,
        height: cg.height,
        bitsPerComponent: 8,
        bytesPerRow: cg.width * 4,
        space: rgbSpace,
        bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
    ) else { return nil }
    ctx.setFillColor(red: 1, green: 1, blue: 1, alpha: 1)
    ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))
    ctx.translateBy(x: w / 2.0, y: h / 2.0)
    ctx.rotate(by: rad)
    ctx.translateBy(x: -w / 2.0, y: -h / 2.0)
    ctx.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
    return ctx.makeImage()
}

func perspectiveAndLighting(_ cg: CGImage) -> CGImage? {
    guard let (w, h, src) = readGrayPixels(cg) else { return nil }
    var out = [UInt8](repeating: 255, count: w * h)
    // Deterministic mild keystone warp + diagonal uneven lighting gradient.
    for y in 0..<h {
        let ny = Double(y) / Double(max(1, h - 1))
        // Narrow slightly toward top edge by ~2.5% each side (simulating tilted phone camera).
        let inset = 0.025 * (1.0 - ny)
        let rowSpan = 1.0 - 2.0 * inset
        let sy = Int((ny * Double(h - 1)).rounded())
        let dstRow = y * w
        let srcRow = sy * w
        for x in 0..<w {
            let nx = Double(x) / Double(max(1, w - 1))
            let sxNorm = (nx - inset) / rowSpan
            let rawVal: Double
            if sxNorm >= 0.0 && sxNorm <= 1.0 {
                let sx = min(max(Int((sxNorm * Double(w - 1)).rounded()), 0), w - 1)
                rawVal = Double(src[srcRow + sx])
            } else {
                rawVal = 255.0
            }
            // Uneven diagonal shadow (1.0 top-left -> 0.68 bottom-right).
            let gain = 1.0 - 0.32 * (0.5 * (nx + ny))
            out[dstRow + x] = UInt8(min(max((rawVal * gain).rounded(), 0.0), 255.0))
        }
    }
    return makeGrayCGImage(w: w, h: h, pixels: out)
}

func downscale(_ cg: CGImage, scale: CGFloat) -> CGImage? {
    let nw = max(1, Int((CGFloat(cg.width) * scale).rounded()))
    let nh = max(1, Int((CGFloat(cg.height) * scale).rounded()))
    guard let ctx = CGContext(
        data: nil,
        width: nw,
        height: nh,
        bitsPerComponent: 8,
        bytesPerRow: nw * 4,
        space: rgbSpace,
        bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
    ) else { return nil }
    ctx.interpolationQuality = .high
    ctx.draw(cg, in: CGRect(x: 0, y: 0, width: nw, height: nh))
    return ctx.makeImage()
}

let targetPages = [1, 3, 5, 6]
for pageNum in targetPages {
    let idx = pageNum - 1
    if let img150 = renderPage(idx, dpi: 150) {
        try writePNG(img150, to: outDir.appendingPathComponent("page_\(pageNum)_150dpi.png"))
        print("Wrote page_\(pageNum)_150dpi.png (\(img150.width)x\(img150.height))")
    }
    if let img200 = renderPage(idx, dpi: 200) {
        try writePNG(img200, to: outDir.appendingPathComponent("page_\(pageNum)_200dpi.png"))
        print("Wrote page_\(pageNum)_200dpi.png (\(img200.width)x\(img200.height))")

        // Generate deterministic degraded variants for page 1 (and mild variants for 3, 5, 6).
        if let jpg = jpegRecompress(img200, quality: 0.60) {
            try writePNG(jpg, to: outDir.appendingPathComponent("page_\(pageNum)_200dpi_jpeg60.png"))
            print("Wrote page_\(pageNum)_200dpi_jpeg60.png")
        }
        if let rot = rotateImage(img200, degrees: 2.0) {
            try writePNG(rot, to: outDir.appendingPathComponent("page_\(pageNum)_200dpi_rot2.png"))
            print("Wrote page_\(pageNum)_200dpi_rot2.png")
        }
        if let persp = perspectiveAndLighting(img200) {
            try writePNG(persp, to: outDir.appendingPathComponent("page_\(pageNum)_200dpi_persp_light.png"))
            print("Wrote page_\(pageNum)_200dpi_persp_light.png")
        }
        if pageNum == 1 {
            if let blurMild = gaussianBlur(img200, radius: 1.5) {
                try writePNG(blurMild, to: outDir.appendingPathComponent("page_1_200dpi_blur_mild.png"))
                print("Wrote page_1_200dpi_blur_mild.png")
            }
            if let blurSevere = gaussianBlur(img200, radius: 4.5) {
                try writePNG(blurSevere, to: outDir.appendingPathComponent("page_1_200dpi_blur_severe.png"))
                print("Wrote page_1_200dpi_blur_severe.png")
            }
            if let tiny = downscale(img200, scale: 0.25) {
                try writePNG(tiny, to: outDir.appendingPathComponent("page_1_tiny.png"))
                print("Wrote page_1_tiny.png (\(tiny.width)x\(tiny.height))")
            }
        }
    }
}
'''

def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--pdf",
        type=Path,
        default=Path("app/src/test/resources/fixtures/mnnit/mnnit_odd_2026_27.pdf"),
    )
    parser.add_argument(
        "--out",
        type=Path,
        default=Path("app/src/test/resources/fixtures/mnnit/images"),
    )
    args = parser.parse_args()
    if not args.pdf.is_file():
        print(f"PDF not found: {args.pdf}", file=sys.stderr)
        return 1

    with tempfile.TemporaryDirectory() as tmp:
        swift_file = Path(tmp) / "render_fixtures.swift"
        swift_file.write_text(SWIFT_RENDERER, encoding="utf-8")
        env = dict(__import__("os").environ)
        cache_dir = str(Path(tmp) / "module_cache")
        env["CLANG_MODULE_CACHE_PATH"] = cache_dir
        proc = subprocess.run(
            ["swift", "-module-cache-path", cache_dir, str(swift_file), str(args.pdf.resolve()), str(args.out.resolve())],
            env=env,
            check=False,
        )
        return proc.returncode

if __name__ == "__main__":
    raise SystemExit(main())
