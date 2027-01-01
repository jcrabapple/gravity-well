package us.snakepit.gravitywell.net

import java.io.IOException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GatewayErrorMapperTest {

    private val snakeCaseRegex = Regex("""\b[a-z]+_[a-z0-9_]+\b""")
    private val httpStatusRegex = Regex("""\b[45]\d{2}\b""")

    private fun assertPlainConciseCopy(banner: ErrorBannerState) {
        assertTrue("Banner message should not be blank", banner.message.isNotBlank())
        assertFalse(
            "Banner message must not leak HTTP status numbers: ${banner.message}",
            httpStatusRegex.containsMatchIn(banner.message),
        )
        assertFalse(
            "Banner message must not leak snake_case codes: ${banner.message}",
            snakeCaseRegex.containsMatchIn(banner.message),
        )
        assertFalse(
            "Banner message must not leak exception class names: ${banner.message}",
            banner.message.contains("Exception") || banner.message.contains("Throwable"),
        )
        val sentenceCount = banner.message.split('.').count { it.trim().isNotEmpty() }
        assertTrue(
            "Banner message should be two sentences or fewer (was $sentenceCount): ${banner.message}",
            sentenceCount <= 2,
        )
    }

    @Test
    fun `maps HTTP 400 to plain guidance with NONE action`() {
        val banner = GatewayErrorMapper.map(
            GatewayHttpException(status = 400, code = "bad_request", message = "400 bad_request: invalid payload"),
        )
        assertEquals(ErrorRecoveryAction.NONE, banner.action)
        assertNull(banner.actionLabel)
        assertPlainConciseCopy(banner)
    }

    @Test
    fun `maps HTTP 401 and 403 to authentication guidance with CHECK_HOST action`() {
        val unauth = GatewayErrorMapper.map(
            GatewayHttpException(status = 401, code = "unauthorized", message = "401 unauthorized: invalid bearer token"),
        )
        assertEquals(ErrorRecoveryAction.CHECK_HOST, unauth.action)
        assertEquals("Check Host", unauth.actionLabel)
        assertPlainConciseCopy(unauth)

        val forbidden = GatewayErrorMapper.map(
            GatewayHttpException(status = 403, code = "forbidden", message = "403 forbidden: scope_denied"),
        )
        assertEquals(ErrorRecoveryAction.CHECK_HOST, forbidden.action)
        assertEquals("Check Host", forbidden.actionLabel)
        assertPlainConciseCopy(forbidden)
    }

    @Test
    fun `maps HTTP 404 to plain guidance with RETRY action`() {
        val banner = GatewayErrorMapper.map(
            GatewayHttpException(status = 404, code = "not_found", message = "404 not_found: session_missing"),
        )
        assertEquals(ErrorRecoveryAction.RETRY, banner.action)
        assertEquals("Retry", banner.actionLabel)
        assertPlainConciseCopy(banner)
    }

    @Test
    fun `maps HTTP 429 to rate-limit guidance with RETRY action`() {
        val banner = GatewayErrorMapper.map(
            GatewayHttpException(status = 429, code = "rate_limited", message = "429 rate_limited: too_many_requests"),
        )
        assertEquals(ErrorRecoveryAction.RETRY, banner.action)
        assertEquals("Retry", banner.actionLabel)
        assertTrue(banner.message.contains("rate-limiting", ignoreCase = true))
        assertPlainConciseCopy(banner)
    }

    @Test
    fun `maps HTTP 502 and 503 to host-unavailable guidance with RETRY action`() {
        val badGateway = GatewayErrorMapper.map(
            GatewayHttpException(status = 502, code = "acp_upstream_error", message = "502 acp_upstream_error: upstream crashed"),
        )
        assertEquals(ErrorRecoveryAction.RETRY, badGateway.action)
        assertEquals("Retry", badGateway.actionLabel)
        assertPlainConciseCopy(badGateway)

        val unavailable = GatewayErrorMapper.map(
            GatewayHttpException(status = 503, code = "service_unavailable", message = "503 service_unavailable: backend restarting"),
        )
        assertEquals(ErrorRecoveryAction.RETRY, unavailable.action)
        assertEquals("Retry", unavailable.actionLabel)
        assertPlainConciseCopy(unavailable)
    }

    @Test
    fun `maps GatewayTlsException to certificate guidance with CHECK_HOST action`() {
        val banner = GatewayErrorMapper.map(
            GatewayTlsException(
                message = "javax.net.ssl.SSLHandshakeException: java.security.cert.CertPathValidatorException",
                cause = SSLHandshakeException("Trust anchor not found"),
            ),
        )
        assertEquals(ErrorRecoveryAction.CHECK_HOST, banner.action)
        assertEquals("Check Host", banner.actionLabel)
        assertTrue(banner.message.contains("certificate", ignoreCase = true))
        assertPlainConciseCopy(banner)
    }

    @Test
    fun `maps GatewayNetworkException to connection guidance with RETRY action`() {
        val banner = GatewayErrorMapper.map(
            GatewayNetworkException(
                message = "java.net.ConnectException: Failed to connect to /100.64.0.1:9340",
                cause = IOException("ECONNREFUSED"),
            ),
        )
        assertEquals(ErrorRecoveryAction.RETRY, banner.action)
        assertEquals("Retry", banner.actionLabel)
        assertTrue(banner.message.contains("connection", ignoreCase = true))
        assertPlainConciseCopy(banner)
    }

    @Test
    fun `maps GatewayProtocolException and unknown Throwable without leaking internals`() {
        val protocol = GatewayErrorMapper.map(
            GatewayProtocolException("Unexpected JSON frame: invalid_rpc_payload"),
        )
        assertEquals(ErrorRecoveryAction.RETRY, protocol.action)
        assertEquals("Retry", protocol.actionLabel)
        assertPlainConciseCopy(protocol)

        val unknown = GatewayErrorMapper.map(
            IllegalStateException("internal_error_code 500 java.io.IOException: broken pipe"),
        )
        assertEquals(ErrorRecoveryAction.RETRY, unknown.action)
        assertEquals("Retry", unknown.actionLabel)
        assertPlainConciseCopy(unknown)
    }

    @Test
    fun `validation helper creates dismiss-only banner`() {
        val banner = GatewayErrorMapper.validation("Usage: /btw <question>")
        assertEquals("Usage: /btw <question>", banner.message)
        assertEquals(ErrorRecoveryAction.NONE, banner.action)
        assertNull(banner.actionLabel)
    }
}
