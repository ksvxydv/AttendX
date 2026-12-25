package io.github.ksvxydv.bunkmath.domain

/**
 * Pure-Kotlin parser and validator for subject meeting URLs.
 *
 * Normalizes `http://` and `https://` schemes case-insensitively, defaults schemeless host URLs
 * (e.g., `meet.google.com/abc-defg-hij`) to `https://`, and rejects blank values, dangerous or
 * unsupported schemes (`javascript:`, `file:`, `data:`, etc.), and host-less URLs (`https://`).
 */
object MeetingUrlParser {

    /**
     * Parses [rawUrl] into a safe normalized `http://` or `https://` URL string, or returns `null`
     * if [rawUrl] is blank, malformed, host-less, or uses a disallowed scheme.
     */
    fun parse(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null

        val schemeSepIdx = trimmed.indexOf("://")
        val normalized = if (schemeSepIdx >= 0) {
            val scheme = trimmed.substring(0, schemeSepIdx).lowercase()
            if (scheme != "http" && scheme != "https") return null
            val rest = trimmed.substring(schemeSepIdx + 3)
            if (rest.isEmpty()) return null
            "$scheme://$rest"
        } else {
            val firstDelim = trimmed.indexOfAny(charArrayOf(':', '/', '?', '#'))
            if (firstDelim >= 0 && trimmed[firstDelim] == ':') {
                val beforeColon = trimmed.substring(0, firstDelim)
                val afterColon = trimmed.substring(firstDelim + 1)
                val portCandidate = afterColon
                    .substringBefore('/')
                    .substringBefore('?')
                    .substringBefore('#')
                val isHostWithPort = beforeColon.isNotEmpty() &&
                    beforeColon.contains('.') &&
                    portCandidate.isNotEmpty() &&
                    portCandidate.all { it.isDigit() }
                if (!isHostWithPort) return null
                "https://$trimmed"
            } else {
                val hostCandidate = if (firstDelim >= 0) {
                    trimmed.substring(0, firstDelim)
                } else {
                    trimmed
                }
                if (hostCandidate.isEmpty() || !hostCandidate.contains('.')) return null
                if (hostCandidate.startsWith('.') || hostCandidate.endsWith('.')) return null
                "https://$trimmed"
            }
        }

        val afterScheme = normalized.substringAfter("://")
        val authority = afterScheme
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
        if (authority.isEmpty()) return null

        val hostPort = authority.substringAfterLast('@')
        if (hostPort.isEmpty()) return null

        val host = if (hostPort.startsWith('[')) {
            val closeIdx = hostPort.indexOf(']')
            if (closeIdx <= 1) return null
            val portPart = hostPort.substring(closeIdx + 1)
            if (portPart.isNotEmpty() && (!portPart.startsWith(':') || !isValidPort(portPart.substring(1)))) {
                return null
            }
            hostPort.substring(1, closeIdx)
        } else {
            val colonIdx = hostPort.indexOf(':')
            if (colonIdx >= 0) {
                if (hostPort.indexOf(':', colonIdx + 1) >= 0) return null
                val port = hostPort.substring(colonIdx + 1)
                if (!isValidPort(port)) return null
                hostPort.substring(0, colonIdx)
            } else {
                hostPort
            }
        }

        if (host.isBlank() || !host.any { it.isLetterOrDigit() }) return null
        if (host.startsWith('.') || host.endsWith('.')) return null
        if (host.contains("..")) return null
        if (!host.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == ':' }) return null
        if (afterScheme.any { !isAllowedUriChar(it) }) return null

        return normalized
    }

    private fun isValidPort(port: String): Boolean {
        if (port.isEmpty() || !port.all { it.isDigit() }) return false
        val value = port.toIntOrNull() ?: return false
        return value in 1..65535
    }

    private fun isAllowedUriChar(ch: Char): Boolean =
        ch.code in 0x21..0x7E && ch !in "<>\"{}|\\^`"
}
