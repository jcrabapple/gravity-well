package us.snakepit.gravitywell.net

import androidx.compose.runtime.Immutable

/**
 * Typed recovery action presented alongside an error banner.
 */
enum class ErrorRecoveryAction {
    RETRY,
    CHECK_HOST,
    NONE,
}

/**
 * Immutable UI model for primary error banners across Gravity Well screens.
 */
@Immutable
data class ErrorBannerState(
    val message: String,
    val action: ErrorRecoveryAction = ErrorRecoveryAction.NONE,
) {
    val actionLabel: String?
        get() = when (action) {
            ErrorRecoveryAction.RETRY -> "Retry"
            ErrorRecoveryAction.CHECK_HOST -> "Check Host"
            ErrorRecoveryAction.NONE -> null
        }
}

/**
 * Maps gateway HTTP, TLS, network, protocol, and generic failures into concise,
 * plain-language [ErrorBannerState] models with actionable recovery intents.
 *
 * Raw HTTP status codes, internal snake_case gateway codes, and raw IO/SSL
 * exception strings are never surfaced in banner copy.
 */
object GatewayErrorMapper {

    fun map(error: Throwable): ErrorBannerState = when (error) {
        is GatewayHttpException -> mapHttpStatus(error.status)
        is GatewayTlsException -> ErrorBannerState(
            message = "Could not verify your host's secure connection. Check your host URL and certificate.",
            action = ErrorRecoveryAction.CHECK_HOST,
        )
        is GatewayNetworkException -> ErrorBannerState(
            message = "Could not reach your host right now. Check your connection and try again.",
            action = ErrorRecoveryAction.RETRY,
        )
        is GatewayProtocolException -> ErrorBannerState(
            message = "Lost sync with your host response. Try again.",
            action = ErrorRecoveryAction.RETRY,
        )
        else -> ErrorBannerState(
            message = "Something went wrong while contacting your host. Try again.",
            action = ErrorRecoveryAction.RETRY,
        )
    }

    /**
     * Builds a dismiss-only banner for local input or workflow validation notices
     * where retrying the exact same input would not help.
     */
    fun validation(message: String): ErrorBannerState = ErrorBannerState(
        message = message,
        action = ErrorRecoveryAction.NONE,
    )

    private fun mapHttpStatus(status: Int): ErrorBannerState = when (status) {
        401 -> ErrorBannerState(
            message = "Host credentials expired or were rejected. Check your host settings to reconnect.",
            action = ErrorRecoveryAction.CHECK_HOST,
        )
        403 -> ErrorBannerState(
            message = "This host denied access to the request. Check your host settings and permissions.",
            action = ErrorRecoveryAction.CHECK_HOST,
        )
        400, 422 -> ErrorBannerState(
            message = "The host rejected that request. Check your input and try again.",
            action = ErrorRecoveryAction.NONE,
        )
        404 -> ErrorBannerState(
            message = "That item could not be found on your host. Refresh and try again.",
            action = ErrorRecoveryAction.RETRY,
        )
        409 -> ErrorBannerState(
            message = "That request conflicted with the current host state. Refresh and try again.",
            action = ErrorRecoveryAction.RETRY,
        )
        413 -> ErrorBannerState(
            message = "The request or attachment is too large for the host to accept.",
            action = ErrorRecoveryAction.NONE,
        )
        415 -> ErrorBannerState(
            message = "The host does not support that file or content format.",
            action = ErrorRecoveryAction.NONE,
        )
        429 -> ErrorBannerState(
            message = "The host is rate-limiting requests right now. Wait a moment and try again.",
            action = ErrorRecoveryAction.RETRY,
        )
        501 -> ErrorBannerState(
            message = "This feature is not supported by your current host version.",
            action = ErrorRecoveryAction.NONE,
        )
        502 -> ErrorBannerState(
            message = "The host service returned an unexpected response. Try again in a moment.",
            action = ErrorRecoveryAction.RETRY,
        )
        503 -> ErrorBannerState(
            message = "Your host is temporarily unavailable. Try again in a moment.",
            action = ErrorRecoveryAction.RETRY,
        )
        in 500..599 -> ErrorBannerState(
            message = "Your host ran into an unexpected problem. Try again in a moment.",
            action = ErrorRecoveryAction.RETRY,
        )
        else -> ErrorBannerState(
            message = "The host could not complete that request. Try again.",
            action = ErrorRecoveryAction.RETRY,
        )
    }
}
