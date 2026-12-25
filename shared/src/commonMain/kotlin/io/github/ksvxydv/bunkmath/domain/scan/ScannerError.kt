package io.github.ksvxydv.bunkmath.domain.scan

/** Quota exhaustion scope parsed from upstream provider / Worker v2 errors. */
enum class QuotaScope {
    MINUTE,
    DAY,
    UNKNOWN,
}

/**
 * Pure-Kotlin error taxonomy for optional Worker v2 / direct BYOK cell repair.
 *
 * Non-negotiable UX guardrail: daily quota exhaustion (`QuotaScope.DAY`) MUST surface a
 * daily-limit message and NEVER tell the user to "wait a minute".
 */
sealed interface ScannerError {
    val detail: String?

    data class QuotaExceeded(
        val scope: QuotaScope,
        val retryAfterSec: Int? = null,
        override val detail: String? = null,
    ) : ScannerError

    data class ServiceBusy(
        val retryAfterSec: Int? = null,
        override val detail: String? = null,
    ) : ScannerError

    data class RateLimited(
        val retryAfterSec: Int? = null,
        override val detail: String? = null,
    ) : ScannerError

    data class InvalidRequest(
        override val detail: String? = null,
    ) : ScannerError

    data class UpstreamFailure(
        override val detail: String? = null,
    ) : ScannerError

    data class Offline(
        override val detail: String? = null,
    ) : ScannerError

    data class Timeout(
        override val detail: String? = null,
    ) : ScannerError

    data class InvalidByokKey(
        override val detail: String? = null,
    ) : ScannerError

    data class Unauthorized(
        override val detail: String? = null,
    ) : ScannerError

    /** Human-readable message preserving exact quota scope and retry hint. */
    fun userMessage(): String = when (this) {
        is QuotaExceeded -> when (scope) {
            QuotaScope.DAY -> DAILY_QUOTA_MESSAGE
            QuotaScope.MINUTE -> if (retryAfterSec != null && retryAfterSec > 0) {
                "Per-minute cloud repair limit reached. Wait ${retryAfterSec}s and try again."
            } else {
                "Per-minute cloud repair limit reached. Wait a minute and try again."
            }
            QuotaScope.UNKNOWN -> if (retryAfterSec != null && retryAfterSec > 0) {
                "Cloud repair quota reached. Try again in ${retryAfterSec}s or add your own API key in Settings."
            } else {
                detail?.takeIf { it.isNotBlank() }
                    ?: "Cloud repair quota reached. You can edit flagged cells manually or add your own API key in Settings."
            }
        }
        is ServiceBusy -> if (retryAfterSec != null && retryAfterSec > 0) {
            "Cloud repair service is temporarily busy. Retry in ${retryAfterSec}s."
        } else {
            "Cloud repair service is temporarily busy. Please try again shortly."
        }
        is RateLimited -> if (retryAfterSec != null && retryAfterSec > 0) {
            "Too many repair requests. Retry in ${retryAfterSec}s."
        } else {
            "Too many repair requests. Please slow down and try again shortly."
        }
        is InvalidRequest -> detail?.takeIf { it.isNotBlank() }
            ?: "This repair request could not be sent."
        is UpstreamFailure -> detail?.takeIf { it.isNotBlank() }
            ?: "Cloud repair could not parse the flagged cells. You can edit them manually."
        is Offline -> "You appear to be offline. On-device results are ready — edit flagged cells manually or reconnect to repair."
        is Timeout -> "Cloud repair timed out. On-device results are intact — please try again."
        is InvalidByokKey -> "Your personal Gemini API key was rejected. Check or clear it in Settings."
        is Unauthorized -> UNAUTHORIZED_MESSAGE
    }

    companion object {
        const val DAILY_QUOTA_MESSAGE: String =
            "Daily cloud repair limit reached — resets tomorrow. You can edit flagged cells manually or add your own API key in Settings."
        const val UNAUTHORIZED_MESSAGE: String =
            "Cloud repair isn't available for this build. Your on-device results are unchanged."
    }
}
