package io.github.ksvxydv.attendx.domain

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DomainPurityTest {

    @Test
    fun domainPackage_containsZeroAndroidOrRoomImports() {
        val candidates = listOf(
            File("src/main/kotlin/io/github/ksvxydv/attendx/domain"),
            File("app/src/main/kotlin/io/github/ksvxydv/attendx/domain"),
        )
        val domainDir = candidates.firstOrNull { it.exists() && it.isDirectory }
            ?: error("Could not locate domain directory from ${File(".").absolutePath}")

        val ktFiles = domainDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("Expected Kotlin files in domain/", ktFiles.isNotEmpty())

        val forbiddenPrefixes = listOf(
            "import android.",
            "import androidx.",
            "import androidx.room.",
            "import dagger.",
            "import javax.inject.",
        )

        val violations = mutableListOf<String>()
        for (file in ktFiles) {
            file.readLines().forEachIndexed { index, line ->
                val trimmed = line.trim()
                if (forbiddenPrefixes.any { trimmed.startsWith(it) }) {
                    violations.add("${file.name}:${index + 1}: $trimmed")
                }
            }
        }

        assertTrue(
            "Forbidden non-pure imports in domain/: ${violations.joinToString("; ")}",
            violations.isEmpty(),
        )
    }
}
