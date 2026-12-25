package io.github.ksvxydv.bunkmath.domain.scan


/**
 * Pure-Kotlin subject-name normalizer and matcher that reconciles abbreviated legend/header
 * names with full cell names and lab/tutorial/lecture variants while keeping `ComponentType`
 * strictly distinct on every slot.
 *
 * Examples matched cleanly:
 * - `"Object Oriented Prog."` <-> `"Object Oriented Programming Lab (P)"` <-> `"OOP"`
 * - `"Computer Arch."` <-> `"Computer Architecture"`
 * - `"Analysis of Algo"` <-> `"Analysis of Algorithms"` <-> `"Analysis of Algorithms Lab (P)"`
 * - `"Operation Research"` <-> `"Operations Research"`
 */
object SubjectNameNormalizer {

    private val TRAILING_COMPONENT_PAREN = Regex(
        """\s*\(\s*(?:L|T|P|P\d+|LEC|LECTURE|LAB|LABS|PRAC|PRACTICAL|TUT|TUTORIAL|\d+[LTP](?:\s*,\s*\d+[LTP])*)\s*\)\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val TRAILING_COMPONENT_WORD = Regex(
        """\s+(?:laboratory|lab|practical|prac|tutorial|tut|lecture|lec)\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private val PUNCT_CLEAN = Regex("""[.,;:!?/()\[\]{}"'`]+""")
    private val MULTI_SPACE = Regex("""\s+""")

    private val STOP_WORDS = setOf("of", "and", "the", "in", "for", "to", "a", "an", "on", "with", "by", "at")

    private val NON_ACADEMIC_PATTERN = Regex(
        """^\s*\(?\s*(?:eaa(?:-[a-z0-9]+)?|lunch(?:\s+break)?|break|recess|free|holiday|tba|nil|na|n/a|-+)\s*\)?\s*$""",
        RegexOption.IGNORE_CASE,
    )

    /** Returns `true` when [rawText] represents a non-academic block (e.g. `(EAA-B)`, `Lunch Break`). */
    fun isNonAcademicActivity(rawText: String?): Boolean {
        val trimmed = rawText?.trim().orEmpty()
        if (trimmed.isEmpty()) return false
        return NON_ACADEMIC_PATTERN.matches(trimmed)
    }

    /** Strips trailing `(L)`/`(T)`/`(P)` and `Lab`/`Tutorial`/`Lecture` markers for display/matching. */
    fun stripComponentSuffix(raw: String): String {
        var cur = raw.trim()
        var prev: String
        do {
            prev = cur
            cur = cur.replace(TRAILING_COMPONENT_PAREN, "").trim()
            cur = cur.replace(TRAILING_COMPONENT_WORD, "").trim()
        } while (cur != prev)
        return cur.replace(MULTI_SPACE, " ").trim()
    }

    /** Returns a normalized lowercase token list stripped of component suffixes and punctuation. */
    fun coreTokens(raw: String): List<String> {
        val stripped = stripComponentSuffix(raw)
            .replace('&', ' ')
            .replace('-', ' ')
            .replace(PUNCT_CLEAN, " ")
            .lowercase()
            .replace(MULTI_SPACE, " ")
            .trim()
        if (stripped.isEmpty()) return emptyList()
        return stripped.split(' ')
            .filter { it.isNotEmpty() }
            .map { tok ->
                // Mild singularization for variants like "Operations" <-> "Operation", "Algorithms" <-> "Algorithm".
                if (tok.length >= 6 && tok.endsWith("s") && !tok.endsWith("ss") && !tok.endsWith("is")) {
                    tok.dropLast(1)
                } else {
                    tok
                }
            }
    }

    /** Returns a canonical subject identity key independent of trailing `Lab`/`(P)` markers. */
    fun canonicalKey(raw: String): String =
        coreTokens(raw).filter { it !in STOP_WORDS }.joinToString(" ")

    /** Returns an uppercase acronym over significant tokens (e.g. `"Object Oriented Programming"` -> `"OOP"`). */
    fun acronym(raw: String): String =
        coreTokens(raw)
            .filter { it !in STOP_WORDS && it.isNotEmpty() }
            .joinToString("") { it.first().uppercaseChar().toString() }

    /**
     * Returns `true` when [a] and [b] refer to the same academic subject despite abbreviations,
     * pluralization, acronym form (`OOP`), or trailing `Lab`/`(P)`/`(L)`/`(T)` suffixes.
     */
    fun areEquivalent(a: String, b: String): Boolean {
        val ta = coreTokens(a).filter { it !in STOP_WORDS }
        val tb = coreTokens(b).filter { it !in STOP_WORDS }
        if (ta.isEmpty() || tb.isEmpty()) return false
        if (ta == tb) return true

        // Acronym match: "OOP" <-> "Object Oriented Prog." / "Object Oriented Programming Lab (P)".
        if (ta.size == 1 && tb.size >= 2 && ta[0].length in 2..6 && ta[0].equals(tb.joinToString("") { it.first().toString() }, ignoreCase = true)) {
            return true
        }
        if (tb.size == 1 && ta.size >= 2 && tb[0].length in 2..6 && tb[0].equals(ta.joinToString("") { it.first().toString() }, ignoreCase = true)) {
            return true
        }

        // Token-by-token prefix abbreviation match:
        // e.g. ["object", "oriented", "prog"] vs ["object", "oriented", "programming"]
        //      ["computer", "arch"] vs ["computer", "architecture"]
        //      ["analysis", "algo"] vs ["analysis", "algorithm"]
        if (ta.size == tb.size) {
            val allMatch = ta.zip(tb).all { (x, y) -> tokensMatchWithAbbreviation(x, y) }
            if (allMatch) return true
        }

        return false
    }

    /** Picks the fuller, cleaner display name between [existing] and [candidate]. */
    fun preferDisplayName(existing: String, candidate: String): String {
        val a = stripComponentSuffix(existing).trimEnd('.', ' ')
        val b = stripComponentSuffix(candidate).trimEnd('.', ' ')
        if (a.isEmpty()) return b
        if (b.isEmpty()) return a
        return if (b.length > a.length) b else a
    }

    private fun tokensMatchWithAbbreviation(a: String, b: String): Boolean {
        if (a == b) return true
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        // Require at least 3 chars for prefix abbreviation to avoid false collisions on short tokens.
        return shorter.length >= 3 && longer.startsWith(shorter)
    }
}
