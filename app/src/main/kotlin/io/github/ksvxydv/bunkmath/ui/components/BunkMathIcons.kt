package io.github.ksvxydv.bunkmath.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Cohesive custom-drawn geometric vector icon system for BunkMath.
 * Uniform 1.5dp stroke weight, rounded caps/joins, and subtle duotone accents
 * inspired by Linear, Nothing, and Cosmos Studio.
 */
object BunkMathIcons {

    private val Ink = SolidColor(Color.Black)

    private inline fun buildIcon(
        name: String,
        block: ImageVector.Builder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(block).build()

    // -------------------------------------------------------------------------
    // Bottom Navigation Icons (Outlined & Selected)
    // -------------------------------------------------------------------------

    /** Today (inactive): Concentric orbital ring with center dot and horizon arc. */
    val TodayOutlined: ImageVector by lazy {
        buildIcon("BunkMath.TodayOutlined") {
            // Outer orbital ring
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3.5f)
                arcTo(8.5f, 8.5f, 0f, true, true, 11.99f, 3.5f)
                close()
            }
            // Inner horizon arc
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(6.6f, 15.2f)
                arcTo(6.2f, 6.2f, 0f, false, true, 17.4f, 15.2f)
            }
            // Center orbital node
            path(fill = Ink) {
                moveTo(12f, 10.2f)
                arcTo(1.8f, 1.8f, 0f, true, true, 11.99f, 10.2f)
                close()
            }
        }
    }

    /** Today (active): Concentric orbital ring with subtle duotone core and beacon dot. */
    val TodaySelected: ImageVector by lazy {
        buildIcon("BunkMath.TodaySelected") {
            // Subtle duotone orbital wash
            path(
                fill = Ink,
                fillAlpha = 0.16f,
            ) {
                moveTo(12f, 3.5f)
                arcTo(8.5f, 8.5f, 0f, true, true, 11.99f, 3.5f)
                close()
            }
            // Outer orbital ring
            path(
                stroke = Ink,
                strokeLineWidth = 1.65f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(12f, 3.5f)
                arcTo(8.5f, 8.5f, 0f, true, true, 11.99f, 3.5f)
                close()
            }
            // Inner horizon arc
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(6.6f, 15.2f)
                arcTo(6.2f, 6.2f, 0f, false, true, 17.4f, 15.2f)
            }
            // Bright center beacon + orbital satellite node
            path(fill = Ink) {
                moveTo(12f, 9.9f)
                arcTo(2.1f, 2.1f, 0f, true, true, 11.99f, 9.9f)
                close()
                moveTo(17.9f, 6.2f)
                arcTo(1.1f, 1.1f, 0f, true, true, 17.89f, 6.2f)
                close()
            }
        }
    }

    /** Subjects (inactive): Layered geometric prism cards. */
    val SubjectsOutlined: ImageVector by lazy {
        buildIcon("BunkMath.SubjectsOutlined") {
            // Back stacked card outline (top-right offset)
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(7.5f, 6.2f)
                verticalLineTo(5.2f)
                arcTo(1.7f, 1.7f, 0f, false, true, 9.2f, 3.5f)
                horizontalLineTo(18.8f)
                arcTo(1.7f, 1.7f, 0f, false, true, 20.5f, 5.2f)
                verticalLineTo(14.8f)
                arcTo(1.7f, 1.7f, 0f, false, true, 18.8f, 16.5f)
                horizontalLineTo(17.8f)
            }
            // Front geometric prism card
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5.2f, 6.5f)
                horizontalLineTo(15.8f)
                arcTo(1.7f, 1.7f, 0f, false, true, 17.5f, 8.2f)
                verticalLineTo(18.8f)
                arcTo(1.7f, 1.7f, 0f, false, true, 15.8f, 20.5f)
                horizontalLineTo(5.2f)
                arcTo(1.7f, 1.7f, 0f, false, true, 3.5f, 18.8f)
                verticalLineTo(8.2f)
                arcTo(1.7f, 1.7f, 0f, false, true, 5.2f, 6.5f)
                close()
            }
            // Inner geometric grid lines
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(7f, 11.2f)
                horizontalLineTo(14f)
                moveTo(7f, 15.2f)
                horizontalLineTo(11.8f)
            }
        }
    }

    /** Subjects (active): Layered geometric prism cards with duotone card surface. */
    val SubjectsSelected: ImageVector by lazy {
        buildIcon("BunkMath.SubjectsSelected") {
            // Front card subtle fill
            path(
                fill = Ink,
                fillAlpha = 0.18f,
            ) {
                moveTo(5.2f, 6.5f)
                horizontalLineTo(15.8f)
                arcTo(1.7f, 1.7f, 0f, false, true, 17.5f, 8.2f)
                verticalLineTo(18.8f)
                arcTo(1.7f, 1.7f, 0f, false, true, 15.8f, 20.5f)
                horizontalLineTo(5.2f)
                arcTo(1.7f, 1.7f, 0f, false, true, 3.5f, 18.8f)
                verticalLineTo(8.2f)
                arcTo(1.7f, 1.7f, 0f, false, true, 5.2f, 6.5f)
                close()
            }
            // Back card
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(7.5f, 6.2f)
                verticalLineTo(5.2f)
                arcTo(1.7f, 1.7f, 0f, false, true, 9.2f, 3.5f)
                horizontalLineTo(18.8f)
                arcTo(1.7f, 1.7f, 0f, false, true, 20.5f, 5.2f)
                verticalLineTo(14.8f)
                arcTo(1.7f, 1.7f, 0f, false, true, 18.8f, 16.5f)
                horizontalLineTo(17.8f)
            }
            // Front card stroke
            path(
                stroke = Ink,
                strokeLineWidth = 1.65f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5.2f, 6.5f)
                horizontalLineTo(15.8f)
                arcTo(1.7f, 1.7f, 0f, false, true, 17.5f, 8.2f)
                verticalLineTo(18.8f)
                arcTo(1.7f, 1.7f, 0f, false, true, 15.8f, 20.5f)
                horizontalLineTo(5.2f)
                arcTo(1.7f, 1.7f, 0f, false, true, 3.5f, 18.8f)
                verticalLineTo(8.2f)
                arcTo(1.7f, 1.7f, 0f, false, true, 5.2f, 6.5f)
                close()
            }
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(7f, 11.2f)
                horizontalLineTo(14f)
                moveTo(7f, 15.2f)
                horizontalLineTo(11.8f)
            }
        }
    }

    /** Timetable (inactive): Precision radial dial / segmented orbital clock. */
    val TimetableOutlined: ImageVector by lazy {
        buildIcon("BunkMath.TimetableOutlined") {
            // Segmented orbital dial (two crisp arcs)
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                // Upper-right to bottom arc
                moveTo(12f, 3.5f)
                arcTo(8.5f, 8.5f, 0f, true, true, 5.5f, 17.5f)
                // Upper-left segment
                moveTo(3.9f, 14.2f)
                arcTo(8.5f, 8.5f, 0f, false, true, 9.2f, 4.0f)
            }
            // Precision hands
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 7.2f)
                verticalLineTo(12f)
                lineTo(15.6f, 14.2f)
            }
            // Cardinal dial ticks
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(12f, 19.2f)
                verticalLineTo(20.5f)
                moveTo(19.2f, 12f)
                horizontalLineTo(20.5f)
            }
        }
    }

    /** Timetable (active): Precision radial dial with subtle duotone quadrant. */
    val TimetableSelected: ImageVector by lazy {
        buildIcon("BunkMath.TimetableSelected") {
            // Subtle duotone dial fill
            path(
                fill = Ink,
                fillAlpha = 0.16f,
            ) {
                moveTo(12f, 3.5f)
                arcTo(8.5f, 8.5f, 0f, true, true, 11.99f, 3.5f)
                close()
            }
            path(
                stroke = Ink,
                strokeLineWidth = 1.65f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(12f, 3.5f)
                arcTo(8.5f, 8.5f, 0f, true, true, 5.5f, 17.5f)
                moveTo(3.9f, 14.2f)
                arcTo(8.5f, 8.5f, 0f, false, true, 9.2f, 4.0f)
            }
            path(
                stroke = Ink,
                strokeLineWidth = 1.65f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 7.2f)
                verticalLineTo(12f)
                lineTo(15.6f, 14.2f)
            }
            path(fill = Ink) {
                moveTo(12f, 10.7f)
                arcTo(1.3f, 1.3f, 0f, true, true, 11.99f, 10.7f)
                close()
            }
        }
    }

    /** Calendar (inactive): Minimalist architectural matrix with highlighted corner node. */
    val CalendarOutlined: ImageVector by lazy {
        buildIcon("BunkMath.CalendarOutlined") {
            // Frame
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5.8f, 5.2f)
                horizontalLineTo(18.2f)
                arcTo(1.8f, 1.8f, 0f, false, true, 20f, 7f)
                verticalLineTo(18.2f)
                arcTo(1.8f, 1.8f, 0f, false, true, 18.2f, 20f)
                horizontalLineTo(5.8f)
                arcTo(1.8f, 1.8f, 0f, false, true, 4f, 18.2f)
                verticalLineTo(7f)
                arcTo(1.8f, 1.8f, 0f, false, true, 5.8f, 5.2f)
                close()
            }
            // Header rule + binding pins
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(4f, 9.5f)
                horizontalLineTo(20f)
                moveTo(8.5f, 3.5f)
                verticalLineTo(6.4f)
                moveTo(15.5f, 3.5f)
                verticalLineTo(6.4f)
            }
            // Matrix nodes
            path(fill = Ink) {
                // Row 1
                moveTo(8.3f, 12.2f)
                arcTo(0.95f, 0.95f, 0f, true, true, 8.29f, 12.2f)
                close()
                moveTo(12f, 12.2f)
                arcTo(0.95f, 0.95f, 0f, true, true, 11.99f, 12.2f)
                close()
                // Row 2
                moveTo(8.3f, 15.6f)
                arcTo(0.95f, 0.95f, 0f, true, true, 8.29f, 15.6f)
                close()
                moveTo(12f, 15.6f)
                arcTo(0.95f, 0.95f, 0f, true, true, 11.99f, 15.6f)
                close()
                // Highlighted top-right node
                moveTo(15.8f, 11.6f)
                arcTo(1.45f, 1.45f, 0f, true, true, 15.79f, 11.6f)
                close()
            }
        }
    }

    /** Calendar (active): Architectural matrix with duotone header band and highlighted node. */
    val CalendarSelected: ImageVector by lazy {
        buildIcon("BunkMath.CalendarSelected") {
            // Subtle duotone header + body wash
            path(
                fill = Ink,
                fillAlpha = 0.18f,
            ) {
                moveTo(5.8f, 5.2f)
                horizontalLineTo(18.2f)
                arcTo(1.8f, 1.8f, 0f, false, true, 20f, 7f)
                verticalLineTo(9.5f)
                horizontalLineTo(4f)
                verticalLineTo(7f)
                arcTo(1.8f, 1.8f, 0f, false, true, 5.8f, 5.2f)
                close()
            }
            path(
                stroke = Ink,
                strokeLineWidth = 1.65f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5.8f, 5.2f)
                horizontalLineTo(18.2f)
                arcTo(1.8f, 1.8f, 0f, false, true, 20f, 7f)
                verticalLineTo(18.2f)
                arcTo(1.8f, 1.8f, 0f, false, true, 18.2f, 20f)
                horizontalLineTo(5.8f)
                arcTo(1.8f, 1.8f, 0f, false, true, 4f, 18.2f)
                verticalLineTo(7f)
                arcTo(1.8f, 1.8f, 0f, false, true, 5.8f, 5.2f)
                close()
            }
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(4f, 9.5f)
                horizontalLineTo(20f)
                moveTo(8.5f, 3.5f)
                verticalLineTo(6.4f)
                moveTo(15.5f, 3.5f)
                verticalLineTo(6.4f)
            }
            path(fill = Ink) {
                moveTo(8.3f, 12.2f)
                arcTo(0.95f, 0.95f, 0f, true, true, 8.29f, 12.2f)
                close()
                moveTo(12f, 12.2f)
                arcTo(0.95f, 0.95f, 0f, true, true, 11.99f, 12.2f)
                close()
                moveTo(8.3f, 15.6f)
                arcTo(0.95f, 0.95f, 0f, true, true, 8.29f, 15.6f)
                close()
                moveTo(12f, 15.6f)
                arcTo(0.95f, 0.95f, 0f, true, true, 11.99f, 15.6f)
                close()
                // Highlighted corner node
                moveTo(15.8f, 11.4f)
                arcTo(1.65f, 1.65f, 0f, true, true, 15.79f, 11.4f)
                close()
            }
        }
    }

    /** Analytics (inactive): Smooth telemetry waveform / rising constellation curve. */
    val AnalyticsOutlined: ImageVector by lazy {
        buildIcon("BunkMath.AnalyticsOutlined") {
            // Subtle baseline
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(3.8f, 19.2f)
                horizontalLineTo(20.2f)
            }
            // Smooth rising telemetry waveform
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4.5f, 15.5f)
                curveTo(6.8f, 15.5f, 7.6f, 10.8f, 10.2f, 10.8f)
                curveTo(12.2f, 10.8f, 12.8f, 13.6f, 14.6f, 13.6f)
                curveTo(16.8f, 13.6f, 17.8f, 8.5f, 19.6f, 6.2f)
            }
            // Constellation nodes
            path(fill = Ink) {
                moveTo(10.2f, 9.5f)
                arcTo(1.3f, 1.3f, 0f, true, true, 10.19f, 9.5f)
                close()
                moveTo(19.6f, 4.8f)
                arcTo(1.45f, 1.45f, 0f, true, true, 19.59f, 4.8f)
                close()
            }
        }
    }

    /** Analytics (active): Telemetry waveform with subtle under-curve wash and bright nodes. */
    val AnalyticsSelected: ImageVector by lazy {
        buildIcon("BunkMath.AnalyticsSelected") {
            // Duotone area fill under waveform
            path(
                fill = Ink,
                fillAlpha = 0.16f,
            ) {
                moveTo(4.5f, 15.5f)
                curveTo(6.8f, 15.5f, 7.6f, 10.8f, 10.2f, 10.8f)
                curveTo(12.2f, 10.8f, 12.8f, 13.6f, 14.6f, 13.6f)
                curveTo(16.8f, 13.6f, 17.8f, 8.5f, 19.6f, 6.2f)
                verticalLineTo(19.2f)
                horizontalLineTo(4.5f)
                close()
            }
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(3.8f, 19.2f)
                horizontalLineTo(20.2f)
            }
            path(
                stroke = Ink,
                strokeLineWidth = 1.65f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4.5f, 15.5f)
                curveTo(6.8f, 15.5f, 7.6f, 10.8f, 10.2f, 10.8f)
                curveTo(12.2f, 10.8f, 12.8f, 13.6f, 14.6f, 13.6f)
                curveTo(16.8f, 13.6f, 17.8f, 8.5f, 19.6f, 6.2f)
            }
            path(fill = Ink) {
                moveTo(10.2f, 9.4f)
                arcTo(1.4f, 1.4f, 0f, true, true, 10.19f, 9.4f)
                close()
                moveTo(14.6f, 12.3f)
                arcTo(1.25f, 1.25f, 0f, true, true, 14.59f, 12.3f)
                close()
                moveTo(19.6f, 4.7f)
                arcTo(1.55f, 1.55f, 0f, true, true, 19.59f, 4.7f)
                close()
            }
        }
    }

    // -------------------------------------------------------------------------
    // Top Bar & Key Action Icons
    // -------------------------------------------------------------------------

    /** Settings: Precision hexagonal aperture / minimal dial (replaces generic gear). */
    val Settings: ImageVector by lazy {
        buildIcon("BunkMath.Settings") {
            // Precision outer hexagon
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3.2f)
                lineTo(19.6f, 7.6f)
                verticalLineTo(16.4f)
                lineTo(12f, 20.8f)
                lineTo(4.4f, 16.4f)
                verticalLineTo(7.6f)
                close()
            }
            // Inner aperture ring
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(12f, 8.7f)
                arcTo(3.3f, 3.3f, 0f, true, true, 11.99f, 8.7f)
                close()
            }
            // Precision dial center node
            path(fill = Ink) {
                moveTo(12f, 11.1f)
                arcTo(0.9f, 0.9f, 0f, true, true, 11.99f, 11.1f)
                close()
            }
        }
    }

    /** Catch-up / Alert Banner: Clean radiating signal pulse icon (replaces generic bell). */
    val SignalPulse: ImageVector by lazy {
        buildIcon("BunkMath.SignalPulse") {
            // Inner + outer radiating wave arcs
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                // Left inner arc
                moveTo(7.8f, 7.8f)
                arcTo(5.9f, 5.9f, 0f, false, false, 7.8f, 16.2f)
                // Right inner arc
                moveTo(16.2f, 7.8f)
                arcTo(5.9f, 5.9f, 0f, false, true, 16.2f, 16.2f)
                // Left outer arc
                moveTo(5.2f, 5.2f)
                arcTo(9.6f, 9.6f, 0f, false, false, 5.2f, 18.8f)
                // Right outer arc
                moveTo(18.8f, 5.2f)
                arcTo(9.6f, 9.6f, 0f, false, true, 18.8f, 18.8f)
            }
            // Core beacon
            path(fill = Ink) {
                moveTo(12f, 9.8f)
                arcTo(2.2f, 2.2f, 0f, true, true, 11.99f, 9.8f)
                close()
            }
        }
    }

    /** Join Meeting: Geometric broadcast / optical portal frame. */
    val JoinMeeting: ImageVector by lazy {
        buildIcon("BunkMath.JoinMeeting") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                // Camera / portal body
                moveTo(4.8f, 6.8f)
                horizontalLineTo(13.8f)
                arcTo(1.7f, 1.7f, 0f, false, true, 15.5f, 8.5f)
                verticalLineTo(15.5f)
                arcTo(1.7f, 1.7f, 0f, false, true, 13.8f, 17.2f)
                horizontalLineTo(4.8f)
                arcTo(1.7f, 1.7f, 0f, false, true, 3.1f, 15.5f)
                verticalLineTo(8.5f)
                arcTo(1.7f, 1.7f, 0f, false, true, 4.8f, 6.8f)
                close()
                // Optical prism wing
                moveTo(15.5f, 10.2f)
                lineTo(20.6f, 7.5f)
                verticalLineTo(16.5f)
                lineTo(15.5f, 13.8f)
            }
            // Live optical core
            path(fill = Ink) {
                moveTo(9.3f, 10.8f)
                arcTo(1.2f, 1.2f, 0f, true, true, 9.29f, 10.8f)
                close()
            }
        }
    }

    /** Add Extra Class: Precision orbital reticle + geometric plus. */
    val AddExtraClass: ImageVector by lazy {
        buildIcon("BunkMath.AddExtraClass") {
            // Subtle corner orbital arc
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(12f, 3.8f)
                arcTo(8.2f, 8.2f, 0f, false, true, 20.2f, 12f)
                moveTo(12f, 20.2f)
                arcTo(8.2f, 8.2f, 0f, false, true, 3.8f, 12f)
            }
            // Center geometric cross
            path(
                stroke = Ink,
                strokeLineWidth = 1.6f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(12f, 7.8f)
                verticalLineTo(16.2f)
                moveTo(7.8f, 12f)
                horizontalLineTo(16.2f)
            }
        }
    }

    /** Mark Whole Day Cancelled: Minimalist ring with precision diagonal slash. */
    val CancelDay: ImageVector by lazy {
        buildIcon("BunkMath.CancelDay") {
            path(
                fill = Ink,
                fillAlpha = 0.08f,
            ) {
                moveTo(12f, 3.5f)
                arcTo(8.5f, 8.5f, 0f, true, true, 11.99f, 3.5f)
                close()
            }
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(12f, 3.5f)
                arcTo(8.5f, 8.5f, 0f, true, true, 11.99f, 3.5f)
                close()
                moveTo(6.3f, 17.7f)
                lineTo(17.7f, 6.3f)
            }
        }
    }

    /** Backup & Restore: Precision geometric telemetry vault / archive tray. */
    val BackupRestore: ImageVector by lazy {
        buildIcon("BunkMath.BackupRestore") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                // Upward transfer stem & chevron
                moveTo(12f, 14.5f)
                verticalLineTo(4.2f)
                moveTo(8.6f, 7.6f)
                lineTo(12f, 4.2f)
                lineTo(15.4f, 7.6f)
                // Sleek open vault tray
                moveTo(4.2f, 13.8f)
                verticalLineTo(17.5f)
                arcTo(1.8f, 1.8f, 0f, false, false, 6f, 19.3f)
                horizontalLineTo(18f)
                arcTo(1.8f, 1.8f, 0f, false, false, 19.8f, 17.5f)
                verticalLineTo(13.8f)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Supporting Cohesive Geometric Glyphs
    // -------------------------------------------------------------------------

    /** Clean 1.5dp geometric plus. */
    val Plus: ImageVector by lazy {
        buildIcon("BunkMath.Plus") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(12f, 5f)
                verticalLineTo(19f)
                moveTo(5f, 12f)
                horizontalLineTo(19f)
            }
        }
    }

    /** Clean 1.5dp geometric minus. */
    val Minus: ImageVector by lazy {
        buildIcon("BunkMath.Minus") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(5.5f, 12f)
                horizontalLineTo(18.5f)
            }
        }
    }

    /** Clean 1.5dp geometric checkmark. */
    val Check: ImageVector by lazy {
        buildIcon("BunkMath.Check") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.6f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5.2f, 12.6f)
                lineTo(9.8f, 17.2f)
                lineTo(19f, 7.2f)
            }
        }
    }

    /** Clean 1.5dp back arrow. */
    val Back: ImageVector by lazy {
        buildIcon("BunkMath.Back") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(19f, 12f)
                horizontalLineTo(5.5f)
                moveTo(10.8f, 6.7f)
                lineTo(5.5f, 12f)
                lineTo(10.8f, 17.3f)
            }
        }
    }

    /** Clean 1.5dp downward chevron. */
    val ChevronDown: ImageVector by lazy {
        buildIcon("BunkMath.ChevronDown") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(6.5f, 9.5f)
                lineTo(12f, 15f)
                lineTo(17.5f, 9.5f)
            }
        }
    }

    /** Clean 1.5dp upward chevron. */
    val ChevronUp: ImageVector by lazy {
        buildIcon("BunkMath.ChevronUp") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(6.5f, 14.5f)
                lineTo(12f, 9f)
                lineTo(17.5f, 14.5f)
            }
        }
    }

    /** Clean 1.5dp left chevron. */
    val ChevronLeft: ImageVector by lazy {
        buildIcon("BunkMath.ChevronLeft") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(14.5f, 6.5f)
                lineTo(9f, 12f)
                lineTo(14.5f, 17.5f)
            }
        }
    }

    /** Clean 1.5dp right chevron. */
    val ChevronRight: ImageVector by lazy {
        buildIcon("BunkMath.ChevronRight") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(9.5f, 6.5f)
                lineTo(15f, 12f)
                lineTo(9.5f, 17.5f)
            }
        }
    }

    /** Minimalist eclipse icon for Appearance / Theme selector. */
    val Appearance: ImageVector by lazy {
        buildIcon("BunkMath.Appearance") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(12f, 3.8f)
                arcTo(8.2f, 8.2f, 0f, true, true, 11.99f, 3.8f)
                close()
            }
            path(
                fill = Ink,
                pathFillType = PathFillType.EvenOdd,
            ) {
                moveTo(12f, 5.8f)
                arcTo(6.2f, 6.2f, 0f, false, true, 12f, 18.2f)
                close()
            }
        }
    }

    /** Minimalist horizon / starlight icon for Holidays. */
    val Holiday: ImageVector by lazy {
        buildIcon("BunkMath.Holiday") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                // Horizon line
                moveTo(3.8f, 16.5f)
                horizontalLineTo(20.2f)
                // Rising celestial arc
                moveTo(7.2f, 16.5f)
                arcTo(4.8f, 4.8f, 0f, false, true, 16.8f, 16.5f)
                // Rays
                moveTo(12f, 5.2f)
                verticalLineTo(7.4f)
                moveTo(6.2f, 8.2f)
                lineTo(7.8f, 9.8f)
                moveTo(17.8f, 8.2f)
                lineTo(16.2f, 9.8f)
            }
        }
    }

    /** Minimalist bento widget icon. */
    val Widget: ImageVector by lazy {
        buildIcon("BunkMath.Widget") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                // Top-left square
                moveTo(4.8f, 4f)
                horizontalLineTo(9.5f)
                arcTo(1f, 1f, 0f, false, true, 10.5f, 5f)
                verticalLineTo(9.5f)
                arcTo(1f, 1f, 0f, false, true, 9.5f, 10.5f)
                horizontalLineTo(4.8f)
                arcTo(1f, 1f, 0f, false, true, 3.8f, 9.5f)
                verticalLineTo(5f)
                arcTo(1f, 1f, 0f, false, true, 4.8f, 4f)
                close()
                // Bottom-left square
                moveTo(4.8f, 13.5f)
                horizontalLineTo(9.5f)
                arcTo(1f, 1f, 0f, false, true, 10.5f, 14.5f)
                verticalLineTo(19f)
                arcTo(1f, 1f, 0f, false, true, 9.5f, 20f)
                horizontalLineTo(4.8f)
                arcTo(1f, 1f, 0f, false, true, 3.8f, 19f)
                verticalLineTo(14.5f)
                arcTo(1f, 1f, 0f, false, true, 4.8f, 13.5f)
                close()
                // Right tall widget panel
                moveTo(14.5f, 4f)
                horizontalLineTo(19.2f)
                arcTo(1f, 1f, 0f, false, true, 20.2f, 5f)
                verticalLineTo(19f)
                arcTo(1f, 1f, 0f, false, true, 19.2f, 20f)
                horizontalLineTo(14.5f)
                arcTo(1f, 1f, 0f, false, true, 13.5f, 19f)
                verticalLineTo(5f)
                arcTo(1f, 1f, 0f, false, true, 14.5f, 4f)
                close()
            }
        }
    }

    /** Minimalist trash / delete glyph. */
    val Delete: ImageVector by lazy {
        buildIcon("BunkMath.Delete") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4.8f, 6.8f)
                horizontalLineTo(19.2f)
                moveTo(9.2f, 6.8f)
                verticalLineTo(4.8f)
                arcTo(1f, 1f, 0f, false, true, 10.2f, 3.8f)
                horizontalLineTo(13.8f)
                arcTo(1f, 1f, 0f, false, true, 14.8f, 4.8f)
                verticalLineTo(6.8f)
                moveTo(6.8f, 6.8f)
                lineTo(7.6f, 18.6f)
                arcTo(1.5f, 1.5f, 0f, false, false, 9.1f, 20f)
                horizontalLineTo(14.9f)
                arcTo(1.5f, 1.5f, 0f, false, false, 16.4f, 18.6f)
                lineTo(17.2f, 6.8f)
            }
        }
    }

    /** Minimalist precision stylus / edit glyph. */
    val Edit: ImageVector by lazy {
        buildIcon("BunkMath.Edit") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4.5f, 19.5f)
                lineTo(5.4f, 15.6f)
                lineTo(16.2f, 4.8f)
                arcTo(1.5f, 1.5f, 0f, false, true, 18.3f, 4.8f)
                lineTo(19.2f, 5.7f)
                arcTo(1.5f, 1.5f, 0f, false, true, 19.2f, 7.8f)
                lineTo(8.4f, 18.6f)
                close()
            }
        }
    }

    /** Minimalist geometric link glyph. */
    val Link: ImageVector by lazy {
        buildIcon("BunkMath.Link") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(10.2f, 13.8f)
                lineTo(13.8f, 10.2f)
                moveTo(8.5f, 11.2f)
                lineTo(6.2f, 13.5f)
                arcTo(3.2f, 3.2f, 0f, false, false, 10.7f, 18f)
                lineTo(13f, 15.7f)
                moveTo(15.5f, 12.8f)
                lineTo(17.8f, 10.5f)
                arcTo(3.2f, 3.2f, 0f, false, false, 13.3f, 6f)
                lineTo(11f, 8.3f)
            }
        }
    }

    /** Minimalist geometric warning diamond. */
    val Warning: ImageVector by lazy {
        buildIcon("BunkMath.Warning") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3.6f)
                lineTo(20.4f, 12f)
                lineTo(12f, 20.4f)
                lineTo(3.6f, 12f)
                close()
                moveTo(12f, 8.4f)
                verticalLineTo(12.6f)
            }
            path(fill = Ink) {
                moveTo(12f, 15.2f)
                arcTo(0.95f, 0.95f, 0f, true, true, 11.99f, 15.2f)
                close()
            }
        }
    }

    /** Minimalist circular check badge. */
    val CheckCircle: ImageVector by lazy {
        buildIcon("BunkMath.CheckCircle") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3.8f)
                arcTo(8.2f, 8.2f, 0f, true, true, 11.99f, 3.8f)
                close()
                moveTo(8.5f, 12.3f)
                lineTo(10.8f, 14.6f)
                lineTo(15.7f, 9.6f)
            }
        }
    }

    /** Minimalist archive box with downward store arrow. */
    val Archive: ImageVector by lazy {
        buildIcon("BunkMath.Archive") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4f, 5.2f)
                horizontalLineTo(20f)
                verticalLineTo(8.6f)
                horizontalLineTo(4f)
                close()
                moveTo(5.6f, 8.6f)
                verticalLineTo(17.8f)
                arcTo(1.5f, 1.5f, 0f, false, false, 7.1f, 19.3f)
                horizontalLineTo(16.9f)
                arcTo(1.5f, 1.5f, 0f, false, false, 18.4f, 17.8f)
                verticalLineTo(8.6f)
                moveTo(10f, 13f)
                horizontalLineTo(14f)
            }
        }
    }

    /** Minimalist unarchive box with upward restore chevron. */
    val Unarchive: ImageVector by lazy {
        buildIcon("BunkMath.Unarchive") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4f, 5.2f)
                horizontalLineTo(20f)
                verticalLineTo(8.6f)
                horizontalLineTo(4f)
                close()
                moveTo(5.6f, 8.6f)
                verticalLineTo(17.8f)
                arcTo(1.5f, 1.5f, 0f, false, false, 7.1f, 19.3f)
                horizontalLineTo(16.9f)
                arcTo(1.5f, 1.5f, 0f, false, false, 18.4f, 17.8f)
                verticalLineTo(8.6f)
                moveTo(12f, 16.2f)
                verticalLineTo(11.4f)
                moveTo(9.8f, 13.4f)
                lineTo(12f, 11.2f)
                lineTo(14.2f, 13.4f)
            }
        }
    }

    /** Minimalist three-dot horizontal overflow trigger. */
    val MoreHoriz: ImageVector by lazy {
        buildIcon("BunkMath.MoreHoriz") {
            path(fill = Ink) {
                moveTo(6.2f, 10.6f)
                arcTo(1.4f, 1.4f, 0f, true, true, 6.19f, 10.6f)
                close()
                moveTo(12f, 10.6f)
                arcTo(1.4f, 1.4f, 0f, true, true, 11.99f, 10.6f)
                close()
                moveTo(17.8f, 10.6f)
                arcTo(1.4f, 1.4f, 0f, true, true, 17.79f, 10.6f)
                close()
            }
        }
    }

    /** Scan Timetable: Precision viewfinder brackets with horizontal scan beam and grid cells. */
    val ScanTimetable: ImageVector by lazy {
        buildIcon("BunkMath.ScanTimetable") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                // Top-left bracket
                moveTo(4f, 8.2f)
                verticalLineTo(5.6f)
                arcTo(1.6f, 1.6f, 0f, false, true, 5.6f, 4f)
                horizontalLineTo(8.2f)
                // Top-right bracket
                moveTo(15.8f, 4f)
                horizontalLineTo(18.4f)
                arcTo(1.6f, 1.6f, 0f, false, true, 20f, 5.6f)
                verticalLineTo(8.2f)
                // Bottom-right bracket
                moveTo(20f, 15.8f)
                verticalLineTo(18.4f)
                arcTo(1.6f, 1.6f, 0f, false, true, 18.4f, 20f)
                horizontalLineTo(15.8f)
                // Bottom-left bracket
                moveTo(8.2f, 20f)
                horizontalLineTo(5.6f)
                arcTo(1.6f, 1.6f, 0f, false, true, 4f, 18.4f)
                verticalLineTo(15.8f)
                // Horizontal scan line across timetable grid
                moveTo(5.8f, 12f)
                horizontalLineTo(18.2f)
                // Miniature timetable rows above/below scan line
                moveTo(7.5f, 8.5f)
                horizontalLineTo(11f)
                moveTo(13.5f, 8.5f)
                horizontalLineTo(16.5f)
                moveTo(7.5f, 15.5f)
                horizontalLineTo(10.5f)
                moveTo(13f, 15.5f)
                horizontalLineTo(16.5f)
            }
        }
    }

    /** Clean 1.5dp geometric close glyph. */
    val Close: ImageVector by lazy {
        buildIcon("BunkMath.Close") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
            ) {
                moveTo(6.5f, 6.5f)
                lineTo(17.5f, 17.5f)
                moveTo(17.5f, 6.5f)
                lineTo(6.5f, 17.5f)
            }
        }
    }

    /** Minimalist geometric gallery / photo frame glyph. */
    val Gallery: ImageVector by lazy {
        buildIcon("BunkMath.Gallery") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(5.5f, 4.2f)
                horizontalLineTo(18.5f)
                arcTo(1.5f, 1.5f, 0f, false, true, 20f, 5.7f)
                verticalLineTo(18.3f)
                arcTo(1.5f, 1.5f, 0f, false, true, 18.5f, 19.8f)
                horizontalLineTo(5.5f)
                arcTo(1.5f, 1.5f, 0f, false, true, 4f, 18.3f)
                verticalLineTo(5.7f)
                arcTo(1.5f, 1.5f, 0f, false, true, 5.5f, 4.2f)
                close()
                moveTo(4.6f, 16.2f)
                lineTo(9.4f, 11.4f)
                lineTo(13.2f, 15.2f)
                lineTo(15.6f, 12.8f)
                lineTo(19.4f, 16.6f)
            }
            path(fill = Ink) {
                moveTo(9f, 8.2f)
                arcTo(1.2f, 1.2f, 0f, true, true, 8.99f, 8.2f)
                close()
            }
        }
    }

    /** Minimalist geometric camera aperture glyph. */
    val Camera: ImageVector by lazy {
        buildIcon("BunkMath.Camera") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(4.8f, 7.2f)
                horizontalLineTo(7.4f)
                lineTo(9f, 5f)
                horizontalLineTo(15f)
                lineTo(16.6f, 7.2f)
                horizontalLineTo(19.2f)
                arcTo(1.6f, 1.6f, 0f, false, true, 20.8f, 8.8f)
                verticalLineTo(17.6f)
                arcTo(1.6f, 1.6f, 0f, false, true, 19.2f, 19.2f)
                horizontalLineTo(4.8f)
                arcTo(1.6f, 1.6f, 0f, false, true, 3.2f, 17.6f)
                verticalLineTo(8.8f)
                arcTo(1.6f, 1.6f, 0f, false, true, 4.8f, 7.2f)
                close()
                moveTo(12f, 9.8f)
                arcTo(3.2f, 3.2f, 0f, true, true, 11.99f, 9.8f)
                close()
            }
        }
    }

    /** Minimalist PDF document sheet glyph. */
    val DocumentPdf: ImageVector by lazy {
        buildIcon("BunkMath.DocumentPdf") {
            path(
                stroke = Ink,
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(6.6f, 3.8f)
                horizontalLineTo(14.2f)
                lineTo(18.6f, 8.2f)
                verticalLineTo(18.6f)
                arcTo(1.6f, 1.6f, 0f, false, true, 17f, 20.2f)
                horizontalLineTo(6.6f)
                arcTo(1.6f, 1.6f, 0f, false, true, 5f, 18.6f)
                verticalLineTo(5.4f)
                arcTo(1.6f, 1.6f, 0f, false, true, 6.6f, 3.8f)
                close()
                moveTo(14.2f, 3.8f)
                verticalLineTo(8.2f)
                horizontalLineTo(18.6f)
                moveTo(8.2f, 12.2f)
                horizontalLineTo(15.4f)
                moveTo(8.2f, 15.6f)
                horizontalLineTo(13.2f)
            }
        }
    }
}
