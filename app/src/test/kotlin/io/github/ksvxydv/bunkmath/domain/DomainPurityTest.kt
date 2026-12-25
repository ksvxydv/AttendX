package io.github.ksvxydv.bunkmath.domain

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DomainPurityTest {

    @Test
    fun domainPackage_containsZeroAndroidOrRoomImports() {
        val sharedDir = locateDir(
            "../shared/src/commonMain/kotlin/io/github/ksvxydv/bunkmath/domain",
            "shared/src/commonMain/kotlin/io/github/ksvxydv/bunkmath/domain",
        )
        val appDomainDir = locateDir(
            "src/main/kotlin/io/github/ksvxydv/bunkmath/domain",
            "app/src/main/kotlin/io/github/ksvxydv/bunkmath/domain",
        )

        val sharedFiles = sharedDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val appDomainFiles = appDomainDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("Expected Kotlin files in shared domain/", sharedFiles.isNotEmpty())

        val androidForbidden = listOf(
            "import android.",
            "import androidx.",
            "import androidx.room.",
            "import dagger.",
            "import javax.inject.",
            "import io.github.ksvxydv.bunkmath.data.",
            "import io.github.ksvxydv.bunkmath.ui.",
            "import io.github.ksvxydv.bunkmath.platform.",
        )
        val commonMainForbidden = androidForbidden + listOf(
            "import java.",
            "import javax.",
        )

        val violations = mutableListOf<String>()
        checkFiles(sharedFiles, commonMainForbidden, "shared", violations)
        checkFiles(appDomainFiles, androidForbidden, "app", violations)

        assertTrue(
            "Forbidden non-pure imports in domain/: ${violations.joinToString("; ")}",
            violations.isEmpty(),
        )
    }

    private fun locateDir(vararg candidates: String): File =
        candidates.map(::File).firstOrNull { it.exists() && it.isDirectory }
            ?: error("Could not locate domain directory from ${File(".").absolutePath}: ${candidates.joinToString()}")

    private fun checkFiles(
        files: List<File>,
        forbiddenPrefixes: List<String>,
        scope: String,
        violations: MutableList<String>,
    ) {
        for (file in files) {
            file.readLines().forEachIndexed { index, line ->
                val trimmed = line.trim()
                if (forbiddenPrefixes.any { trimmed.startsWith(it) }) {
                    violations.add("[$scope] ${file.name}:${index + 1}: $trimmed")
                }
            }
        }
    }
}
