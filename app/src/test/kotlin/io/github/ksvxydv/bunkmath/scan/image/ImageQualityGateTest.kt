package io.github.ksvxydv.bunkmath.scan.image

import io.github.ksvxydv.bunkmath.domain.scan.image.GrayscaleImage
import io.github.ksvxydv.bunkmath.domain.scan.image.ImageQualityGate
import io.github.ksvxydv.bunkmath.domain.scan.image.ImageQualityRejectionReason
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageQualityGateTest {

    @Test
    fun acceptsClean150And200DpiMnnitScreenshots() {
        for (page in listOf(1, 3, 5, 6)) {
            for (dpi in listOf(150, 200)) {
                val name = "page_${page}_${dpi}dpi.png"
                val img = FixtureImageLoader.loadFixtureImage(name)
                val report = ImageQualityGate.evaluate(img)
                println("QUALITY [$name]: accepted=${report.accepted} reasons=${report.reasons} lapVar=${"%.1f".format(report.metrics.laplacianVariance)} spread=${report.metrics.contrastSpread} textH=${"%.1f".format(report.metrics.estimatedTextHeightPx)}")
                assertTrue("Expected $name to be accepted, got ${report.reasons} (${report.metrics})", report.accepted)
            }
        }
    }

    @Test
    fun acceptsMildJpegAndPerspectiveLightingDegradations() {
        for (name in listOf(
            "page_1_200dpi_jpeg60.png",
            "page_1_200dpi_rot2.png",
            "page_1_200dpi_persp_light.png",
        )) {
            val img = FixtureImageLoader.loadFixtureImage(name)
            val report = ImageQualityGate.evaluate(img)
            println("QUALITY [$name]: accepted=${report.accepted} reasons=${report.reasons} lapVar=${"%.1f".format(report.metrics.laplacianVariance)} spread=${report.metrics.contrastSpread} textH=${"%.1f".format(report.metrics.estimatedTextHeightPx)}")
            assertTrue("Expected $name to be accepted, got ${report.reasons} (${report.metrics})", report.accepted)
        }
    }

    @Test
    fun rejectsSeverelyBlurredImage() {
        val img = FixtureImageLoader.loadFixtureImage("page_1_200dpi_blur_severe.png")
        val report = ImageQualityGate.evaluate(img)
        println("QUALITY [page_1_200dpi_blur_severe.png]: accepted=${report.accepted} reasons=${report.reasons} lapVar=${"%.1f".format(report.metrics.laplacianVariance)}")
        assertFalse("Severely blurred image must be rejected", report.accepted)
        assertTrue(
            "Expected TOO_BLURRY, got ${report.reasons}",
            ImageQualityRejectionReason.TOO_BLURRY in report.reasons,
        )
    }

    @Test
    fun rejectsTinyTextLowResolutionImage() {
        val tiny = FixtureImageLoader.loadFixtureImage("page_1_tiny.png")
        val report = ImageQualityGate.evaluate(tiny)
        println("QUALITY [page_1_tiny.png]: accepted=${report.accepted} reasons=${report.reasons} dims=${tiny.width}x${tiny.height} textH=${"%.1f".format(report.metrics.estimatedTextHeightPx)}")
        assertFalse("Tiny low-res image must be rejected", report.accepted)
        assertTrue(
            "Expected UNREADABLE_RESOLUTION or TEXT_TOO_SMALL, got ${report.reasons}",
            ImageQualityRejectionReason.UNREADABLE_RESOLUTION in report.reasons ||
                ImageQualityRejectionReason.TEXT_TOO_SMALL in report.reasons,
        )
    }

    @Test
    fun rejectsTinyTextEvenAtAcceptableImageDimensions() {
        // High resolution canvas (1200x900) containing tiny 4px text bands -> TEXT_TOO_SMALL.
        val w = 1200
        val h = 900
        val luma = ByteArray(w * h) { 250.toByte() }
        for (band in 0 until 24) {
            val y0 = 80 + band * 30
            for (y in y0 until y0 + 4) {
                val row = y * w
                for (x in 100 until w - 100) {
                    if ((x / 2) % 2 == 0) luma[row + x] = 20.toByte()
                }
            }
        }
        val report = ImageQualityGate.evaluate(GrayscaleImage(w, h, luma))
        println("QUALITY [synthetic_tiny_text]: accepted=${report.accepted} reasons=${report.reasons} textH=${"%.1f".format(report.metrics.estimatedTextHeightPx)}")
        assertFalse("Expected TEXT_TOO_SMALL rejection", report.accepted)
        assertTrue(
            "Expected TEXT_TOO_SMALL in ${report.reasons}",
            ImageQualityRejectionReason.TEXT_TOO_SMALL in report.reasons,
        )
    }

    @Test
    fun rejectsWashedOutLowContrastImage() {
        val clean = FixtureImageLoader.loadFixtureImage("page_1_200dpi.png")
        val washed = FixtureImageLoader.washOut(clean, low = 195, high = 230)
        val report = ImageQualityGate.evaluate(washed)
        println("QUALITY [washed_out]: accepted=${report.accepted} reasons=${report.reasons} spread=${report.metrics.contrastSpread} std=${"%.1f".format(report.metrics.lumaStdDev)}")
        assertFalse("Washed-out low contrast image must be rejected", report.accepted)
        assertTrue(
            "Expected LOW_CONTRAST in ${report.reasons}",
            ImageQualityRejectionReason.LOW_CONTRAST in report.reasons,
        )
    }

    @Test
    fun rejectsSyntheticSevereGaussianBlur() {
        val clean = FixtureImageLoader.makeSyntheticGrid()
        val blurred = FixtureImageLoader.boxBlur(clean, radius = 6, passes = 3)
        val report = ImageQualityGate.evaluate(blurred)
        assertFalse("Expected synthetic blur rejection", report.accepted)
        assertTrue(ImageQualityRejectionReason.TOO_BLURRY in report.reasons)
    }
}
