package us.snakepit.gravitywell.ui.console

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.os.Looper
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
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

    @Test
    fun voiceErrorMapperProducesPlainLanguageWithoutRawErrorCodes() {
        val codes = listOf(
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_AUDIO,
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
            999,
        )
        for (code in codes) {
            val msg = VoiceErrorMapper.toUserMessage(code)
            assertTrue("Message for code $code must not be blank", msg.isNotBlank())
            assertFalse("Message must not leak raw code syntax: $msg", msg.contains("code", ignoreCase = true))
            assertFalse("Message must not contain raw digits: $msg", msg.any { it.isDigit() })

            val banner = VoiceErrorMapper.toRecoveryBanner(code, VoiceRecoveryMode.DICTATE)
            val expectedAction = if (code == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                VoiceRecoveryAction.OPEN_SETTINGS
            } else {
                VoiceRecoveryAction.RETRY
            }
            assertEquals(expectedAction, banner.action)
            assertEquals(VoiceRecoveryMode.DICTATE, banner.mode)
        }
    }

    @Test
    fun unavailableSpeechRecognitionReportsRecoveryBannerAndNeverStarts() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        assertFalse(SpeechRecognizer.isRecognitionAvailable(ctx))

        var voiceStartedCount = 0
        var dictationStartedCount = 0
        val errors = mutableListOf<VoiceRecoveryBannerState>()
        val engine = AndroidVoiceEngine(
            context = ctx,
            onDictationPartial = {},
            onDictationFinal = {},
            onVoiceModeUtterance = {},
            onVoiceError = {},
            onVoiceModeStarted = { voiceStartedCount++ },
            onDictationStarted = { dictationStartedCount++ },
            onVoiceRecoveryError = { errors.add(it) },
        )
        try {
            engine.startVoiceMode()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(engine.state.value.isActive)
            assertEquals(0, voiceStartedCount)
            assertEquals(1, errors.size)
            assertEquals(VoiceRecoveryAction.RETRY, errors[0].action)
            assertEquals(VoiceRecoveryMode.VOICE, errors[0].mode)
            assertEquals(VoiceErrorMapper.UNAVAILABLE_MESSAGE, errors[0].message)

            engine.startDictation()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(engine.state.value.isDictating)
            assertEquals(0, dictationStartedCount)
            assertEquals(2, errors.size)
            assertEquals(VoiceRecoveryAction.RETRY, errors[1].action)
            assertEquals(VoiceRecoveryMode.DICTATE, errors[1].mode)
        } finally {
            engine.release()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun insufficientPermissionsDuringVoiceCallReportsOpenSettingsBeforeStop() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        registerFakeRecognitionService(ctx)

        var startedCount = 0
        val recoveryBanners = mutableListOf<VoiceRecoveryBannerState>()
        val engine = AndroidVoiceEngine(
            context = ctx,
            onDictationPartial = {},
            onDictationFinal = {},
            onVoiceModeUtterance = {},
            onVoiceError = {},
            onVoiceModeStarted = { startedCount++ },
            onVoiceRecoveryError = { recoveryBanners.add(it) },
        )
        try {
            engine.startVoiceMode()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(engine.state.value.isActive)
            assertEquals(1, startedCount)

            engine.handleRecognitionError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
            shadowOf(Looper.getMainLooper()).idle()

            assertFalse("Voice mode must stop after permission revocation", engine.state.value.isActive)
            val banner = recoveryBanners.lastOrNull()
            assertNotNull("Permission recovery banner must be reported before stopVoiceMode()", banner)
            assertEquals(VoiceRecoveryAction.OPEN_SETTINGS, banner!!.action)
            assertEquals("Open Settings", banner.actionLabel)
            assertEquals(VoiceRecoveryMode.VOICE, banner.mode)
            assertEquals(VoiceErrorMapper.PERMISSION_REQUIRED_MESSAGE, banner.message)
        } finally {
            engine.release()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun dictationErrorEmitsPlainLanguageRecoveryBanner() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        registerFakeRecognitionService(ctx)

        val recoveryBanners = mutableListOf<VoiceRecoveryBannerState>()
        val engine = AndroidVoiceEngine(
            context = ctx,
            onDictationPartial = {},
            onDictationFinal = {},
            onVoiceModeUtterance = {},
            onVoiceError = {},
            onVoiceRecoveryError = { recoveryBanners.add(it) },
        )
        try {
            engine.startDictation()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(engine.state.value.isDictating)

            engine.handleRecognitionError(SpeechRecognizer.ERROR_AUDIO)
            shadowOf(Looper.getMainLooper()).idle()

            assertFalse(engine.state.value.isDictating)
            val banner = recoveryBanners.single()
            assertEquals(VoiceRecoveryAction.RETRY, banner.action)
            assertEquals(VoiceRecoveryMode.DICTATE, banner.mode)
            assertFalse(banner.message.contains("code", ignoreCase = true))
            assertTrue(banner.message.contains("microphone", ignoreCase = true))
        } finally {
            engine.release()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun registerFakeRecognitionService(ctx: Context) {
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
    }
}
