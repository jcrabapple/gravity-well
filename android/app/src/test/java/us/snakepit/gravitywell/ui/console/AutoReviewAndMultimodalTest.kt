package us.snakepit.gravitywell.ui.console

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import us.snakepit.gravitywell.service.KeepaliveCoordinator

class AutoReviewAndMultimodalTest {

    @Test
    fun attachmentSnifferAcceptsAudioVideoAndPdf() {
        val wav = byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            0x24, 0x00, 0x00, 0x00,
            'W'.code.toByte(), 'A'.code.toByte(), 'V'.code.toByte(), 'E'.code.toByte(),
        )
        val mp3 = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0)
        val ogg = byteArrayOf('O'.code.toByte(), 'g'.code.toByte(), 'g'.code.toByte(), 'S'.code.toByte(), 0, 2)
        val flac = byteArrayOf('f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte(), 0, 0)
        val aac = byteArrayOf(0xFF.toByte(), 0xF1.toByte(), 0x50, 0x80.toByte())
        val m4a = byteArrayOf(
            0, 0, 0, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'M'.code.toByte(), '4'.code.toByte(), 'A'.code.toByte(), ' '.code.toByte(),
        )
        val mp4 = byteArrayOf(
            0, 0, 0, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
        )
        val mov = byteArrayOf(
            0, 0, 0, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'q'.code.toByte(), 't'.code.toByte(), ' '.code.toByte(), ' '.code.toByte(),
        )
        val webm = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x01)
        val pdf = "%PDF-1.7\n".toByteArray()

        val cases = listOf(
            Triple("clip.wav", wav, "audio/x-wav") to "audio/wav",
            Triple("voice.mp3", mp3, "audio/mp3") to "audio/mpeg",
            Triple("memo.ogg", ogg, "audio/ogg") to "audio/ogg",
            Triple("track.flac", flac, "audio/x-flac") to "audio/flac",
            Triple("note.aac", aac, "audio/aac") to "audio/aac",
            Triple("memo.m4a", m4a, "audio/x-m4a") to "audio/mp4",
            Triple("demo.mp4", mp4, "video/mp4") to "video/mp4",
            Triple("clip.mov", mov, "video/quicktime") to "video/quicktime",
            Triple("screen.webm", webm, "video/webm") to "video/webm",
            Triple("voice.weba", webm, "audio/webm") to "audio/webm",
            Triple("spec.pdf", pdf, "application/pdf") to "application/pdf",
        )

        for ((input, expectedMime) in cases) {
            val res = AttachmentSniffer.sniffAndValidate(input.second, input.first, input.third)
            assertTrue("Expected Valid for ${input.first}, got $res", res is SniffedAttachmentResult.Valid)
            assertEquals(expectedMime, (res as SniffedAttachmentResult.Valid).mimeType)
        }
    }

    @Test
    fun parseAutoReviewAndReducerPreserveEscalationMetadata() {
        val arJson = Json.parseToJsonElement(
            """{"decision":"escalated","mode":"auto","trigger":{"type":"default_fallback"}}""",
        ).jsonObject
        val parsed = parseAutoReview(arJson)
        assertNotNull(parsed)
        assertEquals("Escalated", parsed!!.badge)
        assertEquals("auto mode · default fallback", parsed.detail)
        assertTrue(parsed.escalated)

        val approvedJson = Json.parseToJsonElement(
            """{"decision":"auto_approved","mode":"accept-edits","trigger":{"reason":"workspace edit"}}""",
        ).jsonObject
        val approved = parseAutoReview(approvedJson)
        assertNotNull(approved)
        assertEquals("Auto-approved", approved!!.badge)
        assertFalse(approved.escalated)
        assertNull(parseAutoReview(null))

        var state = ReducedSessionState(sessionId = "sess_ar_1")
        state = ConsoleStreamReducer.applyEvent(
            state = state,
            seq = 1,
            cursor = 1,
            type = "tool_call",
            ts = "2026-12-09T12:00:00Z",
            payload = Json.parseToJsonElement(
                """{"tool_call_id":"tc_1","title":"echo test >> ~/.bashrc","kind":"execute","status":"in_progress"}""",
            ).jsonObject,
        )
        state = ConsoleStreamReducer.applyEvent(
            state = state,
            seq = 2,
            cursor = 2,
            type = "tool_call_update",
            ts = "2026-12-09T12:00:01Z",
            payload = Json.parseToJsonElement(
                """{"tool_call_id":"tc_1","status":"pending","auto_review":{"decision":"escalated","mode":"auto","trigger":{"type":"default_fallback"}}}""",
            ).jsonObject,
        )
        state = ConsoleStreamReducer.applyEvent(
            state = state,
            seq = 3,
            cursor = 3,
            type = "tool_call_update",
            ts = "2026-12-09T12:00:02Z",
            payload = Json.parseToJsonElement(
                """{"tool_call_id":"tc_1","status":"failed"}""",
            ).jsonObject,
        )

        val toolItem = state.ledger.filterIsInstance<LedgerItem.ToolCallBlock>().single()
        assertEquals("failed", toolItem.status)
        assertEquals("Escalated", toolItem.autoReview?.badge)
        assertEquals("auto mode · default fallback", toolItem.autoReview?.detail)

        val permPayload = Json.parseToJsonElement(
            """{"request_id":"perm_1","tool_call":{"title":"echo test >> ~/.bashrc","kind":"execute"},"options":[{"optionId":"allow","name":"Allow","kind":"allow_once"}],"auto_review":{"decision":"escalated","mode":"auto","trigger":{"type":"default_fallback"}}}""",
        ).jsonObject
        state = ConsoleStreamReducer.applyEvent(
            state = state,
            seq = 4,
            cursor = 4,
            type = "permission_requested",
            ts = "2026-12-09T12:00:03Z",
            payload = permPayload,
        )
        assertEquals(1, state.pendingPermissions.size)
        assertEquals(arJson, state.pendingPermissions.first().autoReview)

        val summary = KeepaliveCoordinator.extractPermissionSummary(permPayload)
        assertTrue(summary.contains("auto mode · default fallback"))
    }
}
