package io.github.ksvxydv.bunkmath.ui.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SettingsByokCopyTest {

    @Test
    fun byokCopy_disclosesRepairAndAiVisionDirectRoutingAndWorkerCaching() {
        val candidates = listOf(
            File("src/main/kotlin/io/github/ksvxydv/bunkmath/ui/settings/SettingsScreen.kt"),
            File("app/src/main/kotlin/io/github/ksvxydv/bunkmath/ui/settings/SettingsScreen.kt"),
        )
        val source = candidates.firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
            ?: error("Could not locate SettingsScreen.kt from ${File(".").absolutePath}")

        assertFalse(
            "Settings BYOK copy must not claim key is only used after daily limits",
            source.contains("after daily limits", ignoreCase = true),
        )
        assertTrue(
            "Settings BYOK copy must disclose both Repair flagged cells and Scan with AI Vision",
            source.contains("Repair flagged cells") && source.contains("Scan with AI Vision"),
        )
        assertTrue(
            "Settings BYOK copy must clarify digital PDFs parse offline without using the key",
            source.contains("digital PDFs parse 100% offline", ignoreCase = true),
        )
        assertTrue(
            "Settings BYOK copy must document direct Gemini routing and Cloudflare Worker 24h cache when no key is set",
            source.contains("x-goog-api-key") &&
                source.contains("Cloudflare Worker") &&
                source.contains("24 hours"),
        )
        assertTrue(
            "Settings BYOK copy must state key is excluded from backups",
            source.contains("never included in backups", ignoreCase = true),
        )
    }
}
