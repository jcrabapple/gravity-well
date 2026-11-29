package us.snakepit.gravitywell.ui.console

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.os.Looper
import android.speech.RecognitionService
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class VoiceModeEngineTest {

    @Test
    fun speechFormatterStripsCodeBlocksAndMarkdown() {
        val md = """
            ### Fixed the bug
            Updated `ConsoleSubcomponents.kt` to use a **two-tier** layout.
            ```kotlin
            fun demo() = println("secret")
            ```
            See [docs](https://example.com) for details.
        """.trimIndent()

        val spoken = VoiceSpeechFormatter.toSpokenText(md)
        assertFalse(spoken.contains("```"))
        assertFalse(spoken.contains("println"))
        assertTrue(spoken.contains("Fixed the bug"))
        assertTrue(spoken.contains("two-tier"))
        assertTrue(spoken.contains("Code details are in the chat."))
    }

    @Test
    fun commandParserHandlesPermissionsStopAndEndCall() {
        assertEquals(
            VoiceIntent.EndCall,
            VoiceCommandParser.parseUtterance("End the call", hasPendingPermission = false, isTurnActive = false),
        )
        assertEquals(
            VoiceIntent.StopTurn,
            VoiceCommandParser.parseUtterance("cancel that", hasPendingPermission = false, isTurnActive = true),
        )
        assertEquals(
            VoiceIntent.PermissionDecision("allow_once"),
            VoiceCommandParser.parseUtterance("Allow it just this once", hasPendingPermission = true, isTurnActive = true),
        )
        assertEquals(
            VoiceIntent.PermissionDecision("allow_rule"),
            VoiceCommandParser.parseUtterance("Always allow this", hasPendingPermission = true, isTurnActive = true),
        )
        assertEquals(
            VoiceIntent.PermissionDecision("deny"),
            VoiceCommandParser.parseUtterance("No, don't do that", hasPendingPermission = true, isTurnActive = true),
        )
        assertEquals(
            VoiceIntent.PromptText("Check the failing unit tests"),
            VoiceCommandParser.parseUtterance("Check the failing unit tests", hasPendingPermission = false, isTurnActive = false),
        )
    }

    @Test
    fun destructiveCommandGuardFlagsDangerousShellCommands() {
        assertTrue(VoiceCommandParser.isDestructiveCommand("rm -rf build/"))
        assertTrue(VoiceCommandParser.isDestructiveCommand("sudo systemctl restart foo"))
        assertTrue(VoiceCommandParser.isDestructiveCommand("git push --force origin main"))
        assertFalse(VoiceCommandParser.isDestructiveCommand("pytest -q tests/"))
    }

    @Test
    fun commandParserRejectsNegatedAllowUtterances() {
        val negatedPhrases = listOf(
            "don't allow",
            "don't allow that",
            "I don't want to allow that",
            "do not allow",
            "never allow",
            "don't always allow",
            "do not approve",
            "don't go ahead",
            "nope",
        )
        for (phrase in negatedPhrases) {
            assertEquals(
                "Expected '$phrase' to resolve as deny",
                VoiceIntent.PermissionDecision("deny"),
                VoiceCommandParser.parseUtterance(phrase, hasPendingPermission = true, isTurnActive = true),
            )
        }

        // Non-negated allow with trailing "don't worry" must still allow once
        assertEquals(
            VoiceIntent.PermissionDecision("allow_once"),
            VoiceCommandParser.parseUtterance("allow it, don't worry", hasPendingPermission = true, isTurnActive = true),
        )
    }

    @Test
    fun voiceEngineRecoversFromProcessingWhenPromptSubmissionFails() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val resolveInfo = ResolveInfo().apply {
            serviceInfo = ServiceInfo().apply {
                packageName = ctx.packageName
                name = "FakeRecognitionService"
            }
        }
        @Suppress("DEPRECATION")
        shadowOf(ctx.packageManager).addResolveInfoForIntent(
            Intent(RecognitionService.SERVICE_INTERFACE),
            resolveInfo,
        )

        val engine = AndroidVoiceEngine(
            context = ctx,
            onDictationPartial = {},
            onDictationFinal = {},
            onVoiceModeUtterance = {},
            onVoiceError = {},
        )
        try {
            engine.toggleAgentMuted()
            shadowOf(Looper.getMainLooper()).idle()

            engine.startVoiceMode()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(engine.state.value.isActive)

            engine.setWorkingHint("Working on your request...")
            assertEquals(VoiceModePhase.PROCESSING, engine.state.value.phase)

            engine.onPromptSubmissionFailed("Gateway 502 Bad Gateway")
            shadowOf(Looper.getMainLooper()).idle()

            assertNotEquals(
                "Engine must not remain stuck in PROCESSING when prompt submission fails",
                VoiceModePhase.PROCESSING,
                engine.state.value.phase,
            )
            assertEquals(VoiceModePhase.LISTENING, engine.state.value.phase)
            assertEquals("Gateway 502 Bad Gateway", engine.state.value.errorMessage)
        } finally {
            engine.release()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
