package io.github.ksvxydv.attendx.platform.notification

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.attendx.domain.model.ComponentType
import io.github.ksvxydv.attendx.domain.model.Subject
import io.github.ksvxydv.attendx.domain.model.TimetableSlot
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
    fun buildClassEndNotification_attachesThreeBroadcastActionsAndDirectJoinMeetingActivity() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val helper = NotificationHelper(context)

        val subject = Subject(
            id = "sub-1",
            semesterId = "sem-1",
            name = "Operating Systems",
            colorArgb = 0xFF00897B,
            meetingUrl = "https://meet.google.com/abc-defg-hij",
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

        assertEquals(4, notification.actions.size)
        assertEquals(listOf("Present", "Absent", "Cancelled", "Join Meeting"), notification.actions.map { it.title })

        notification.actions.take(3).forEach { action ->
            val shadowPi = Shadows.shadowOf(action.actionIntent)
            assertTrue("Expected broadcast PendingIntent for ${action.title}", shadowPi.isBroadcastIntent)
            assertEquals(NotificationHelper.ACTION_MARK_ATTENDANCE, shadowPi.savedIntent.action)
            assertEquals(
                NotificationActionReceiver::class.java.name,
                shadowPi.savedIntent.component?.className,
            )
        }

        val joinAction = notification.actions[3]
        val joinShadowPi = Shadows.shadowOf(joinAction.actionIntent)
        assertTrue("Join Meeting MUST be a direct activity PendingIntent", joinShadowPi.isActivityIntent)
        assertEquals(Intent.ACTION_VIEW, joinShadowPi.savedIntent.action)
        assertEquals(Uri.parse("https://meet.google.com/abc-defg-hij"), joinShadowPi.savedIntent.data)
    }

    @Test
    fun buildClassEndNotification_omitsJoinMeetingWhenUrlMissing() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val helper = NotificationHelper(context)
        val subject = Subject(
            id = "sub-1",
            semesterId = "sem-1",
            name = "Discrete Math",
            colorArgb = 0xFF3949AB,
            meetingUrl = null,
        )
        val slot = TimetableSlot(
            id = "slot-1",
            subjectId = subject.id,
            componentType = ComponentType.TUTORIAL,
            units = 1,
            dayOfWeek = 2,
            startTimeMinutes = 9 * 60,
            endTimeMinutes = 10 * 60,
            effectiveFromEpochDay = 20_000L,
        )

        val notification = helper.buildClassEndNotification(slot, subject, 20_005L)
        assertEquals(3, notification.actions.size)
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
