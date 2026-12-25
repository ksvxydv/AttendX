package io.github.ksvxydv.bunkmath.platform.notification

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.MainActivity
import io.github.ksvxydv.bunkmath.domain.model.ComponentType
import io.github.ksvxydv.bunkmath.domain.model.Subject
import io.github.ksvxydv.bunkmath.domain.model.TimetableSlot
import io.github.ksvxydv.bunkmath.ui.components.BunkMathFormatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class NotificationHelperTest {

    @Test
    fun buildClassEndNotification_keepsThreeActionsAndRoutesBodyTapToNormalizedMeetingUrl() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val helper = NotificationHelper(context)

        val subject = Subject(
            id = "sub-1",
            semesterId = "sem-1",
            name = "Operating Systems",
            colorArgb = 0xFF00897B,
            meetingUrl = "meet.google.com/abc-defg-hij",
        )
        val slot = TimetableSlot(
            id = "slot-1",
            subjectId = subject.id,
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = 1,
            startTimeMinutes = 10 * 60,
            endTimeMinutes = 11 * 60,
            roomNumber = "LH-2",
            effectiveFromEpochDay = 20_000L,
        )

        val notification = helper.buildClassEndNotification(
            slot = slot,
            subject = subject,
            dateEpochDay = 20_005L,
        )

        assertTrue("Android SystemUI caps actions at 3", notification.actions.size <= 3)
        assertEquals(listOf("Present", "Absent", "Cancelled"), notification.actions.map { it.title })

        notification.actions.forEach { action ->
            val shadowPi = Shadows.shadowOf(action.actionIntent)
            assertTrue("Expected broadcast PendingIntent for ${action.title}", shadowPi.isBroadcastIntent)
            assertEquals(NotificationHelper.ACTION_MARK_ATTENDANCE, shadowPi.savedIntent.action)
            assertEquals(
                NotificationActionReceiver::class.java.name,
                shadowPi.savedIntent.component?.className,
            )
            assertEquals("slot-1", shadowPi.savedIntent.getStringExtra(NotificationHelper.EXTRA_SLOT_ID))
            assertEquals("sub-1", shadowPi.savedIntent.getStringExtra(NotificationHelper.EXTRA_SUBJECT_ID))
        }

        val contentShadowPi = Shadows.shadowOf(notification.contentIntent)
        assertTrue("Meeting URL body tap MUST be a direct activity PendingIntent", contentShadowPi.isActivityIntent)
        assertEquals(Intent.ACTION_VIEW, contentShadowPi.savedIntent.action)
        assertEquals(Uri.parse("https://meet.google.com/abc-defg-hij"), contentShadowPi.savedIntent.data)

        val text = notification.extras.getCharSequence(NotificationCompat.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue("Expected tap-to-join hint in notification text, got: $text", text.contains("Tap to join meeting"))
        assertTrue(
            "Class-end notification must set FLAG_ONLY_ALERT_ONCE",
            (notification.flags and android.app.Notification.FLAG_ONLY_ALERT_ONCE) != 0,
        )
    }

    @Test
    fun buildClassEndNotification_fallsBackToMainActivityWhenUrlMissingOrInvalid() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val helper = NotificationHelper(context)
        val slot = TimetableSlot(
            id = "slot-1",
            subjectId = "sub-1",
            componentType = ComponentType.TUTORIAL,
            units = 1,
            dayOfWeek = 2,
            startTimeMinutes = 9 * 60,
            endTimeMinutes = 10 * 60,
            effectiveFromEpochDay = 20_000L,
        )

        listOf(null, "", "javascript:alert(1)").forEach { rawUrl ->
            val subject = Subject(
                id = "sub-1",
                semesterId = "sem-1",
                name = "Discrete Math",
                colorArgb = 0xFF3949AB,
                meetingUrl = rawUrl,
            )

            val notification = helper.buildClassEndNotification(slot, subject, 20_005L)
            assertEquals(3, notification.actions.size)
            val contentShadowPi = Shadows.shadowOf(notification.contentIntent)
            assertTrue("Fallback contentIntent must be an activity PendingIntent", contentShadowPi.isActivityIntent)
            assertEquals(
                "Expected MainActivity fallback for meetingUrl=$rawUrl",
                MainActivity::class.java.name,
                contentShadowPi.savedIntent.component?.className,
            )
        }
    }

    @Test
    fun buildClassEndNotification_usesCanonicalTimeRangeFormat() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val helper = NotificationHelper(context)
        val subject = Subject(
            id = "sub-1",
            semesterId = "sem-1",
            name = "Signals",
            colorArgb = 0xFF00897B,
        )
        val slot = TimetableSlot(
            id = "slot-1",
            subjectId = subject.id,
            componentType = ComponentType.LECTURE,
            units = 1,
            dayOfWeek = 1,
            startTimeMinutes = (9 * 60) + 5,
            endTimeMinutes = (14 * 60) + 30,
            roomNumber = "LH-1",
            effectiveFromEpochDay = 20_000L,
        )

        val notification = helper.buildClassEndNotification(slot, subject, 20_005L)
        val expectedRange = BunkMathFormatters.formatTimeRange(slot.startTimeMinutes, slot.endTimeMinutes)
        val bodyText = notification.extras.getCharSequence(NotificationCompat.EXTRA_TEXT)?.toString().orEmpty()
        assertTrue("Expected canonical time range '$expectedRange' in '$bodyText'", bodyText.contains(expectedRange))
        assertFalse("Expected no 12h AM/PM time in '$bodyText'", bodyText.contains("AM") || bodyText.contains("PM"))
    }

    @Test
    fun manifestGuardrails_noUseExactAlarmAndNotificationReceiverNotExported() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_RECEIVERS,
        )
        val permissions = packageInfo.requestedPermissions?.toList().orEmpty()
        assertFalse(
            "USE_EXACT_ALARM must NEVER be declared",
            permissions.contains("android.permission.USE_EXACT_ALARM"),
        )
        assertTrue(permissions.contains("android.permission.SCHEDULE_EXACT_ALARM"))

        val actionReceiverInfo = packageInfo.receivers?.firstOrNull {
            it.name == NotificationActionReceiver::class.java.name
        }
        assertNotNull(actionReceiverInfo)
        assertFalse("NotificationActionReceiver must not be exported", actionReceiverInfo!!.exported)

        val manifestFile = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        ).firstOrNull { it.exists() }
        assertNotNull(manifestFile)
        assertFalse(manifestFile!!.readText().contains("USE_EXACT_ALARM"))
    }
}
