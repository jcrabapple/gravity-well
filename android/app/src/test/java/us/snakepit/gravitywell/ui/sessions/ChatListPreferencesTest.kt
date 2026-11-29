package us.snakepit.gravitywell.ui.sessions

import android.content.Context
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.io.File
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import us.snakepit.gravitywell.cache.GravityWellDbHelper
import us.snakepit.gravitywell.cache.OfflineCacheStore
import us.snakepit.gravitywell.security.AndroidKeyStoreCipherEngine
import us.snakepit.gravitywell.security.EncryptedPayload
import us.snakepit.gravitywell.security.TokenVault
import us.snakepit.gravitywell.security.VaultCipherEngine
import us.snakepit.gravitywell.ui.shell.ShellController

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ChatListPreferencesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class TestAesGcmEngine : VaultCipherEngine {
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        override fun encrypt(plaintext: ByteArray): EncryptedPayload {
            val cipher = Cipher.getInstance(AndroidKeyStoreCipherEngine.TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val ct = cipher.doFinal(plaintext)
            return EncryptedPayload(iv = cipher.iv, ciphertext = ct)
        }
        override fun decrypt(payload: EncryptedPayload): ByteArray {
            val cipher = Cipher.getInstance(AndroidKeyStoreCipherEngine.TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, payload.iv))
            return cipher.doFinal(payload.ciphertext)
        }
    }

    @Test
    fun `storage parsing defaults to comfortable and toggles cleanly`() {
        assertEquals(ChatListDensity.COMFORTABLE, ChatListDensity.fromStorageValue(null))
        assertEquals(ChatListDensity.COMFORTABLE, ChatListDensity.fromStorageValue(""))
        assertEquals(ChatListDensity.COMFORTABLE, ChatListDensity.fromStorageValue("unknown"))
        assertEquals(ChatListDensity.COMFORTABLE, ChatListDensity.fromStorageValue("comfortable"))
        assertEquals(ChatListDensity.COMPACT, ChatListDensity.fromStorageValue("compact"))
        assertEquals(ChatListDensity.COMPACT, ChatListDensity.fromStorageValue(" COMPACT "))

        assertEquals(ChatListDensity.COMPACT, ChatListDensity.COMFORTABLE.toggle())
        assertEquals(ChatListDensity.COMFORTABLE, ChatListDensity.COMPACT.toggle())
    }

    @Test
    fun `compact metrics are strictly denser than comfortable while preserving 48dp touch floor`() {
        val comfortable = ChatListDensity.COMFORTABLE.metrics()
        val compact = ChatListDensity.COMPACT.metrics()

        assertTrue(compact.listItemSpacing < comfortable.listItemSpacing)
        assertTrue(compact.rowVerticalPadding < comfortable.rowVerticalPadding)
        assertTrue(compact.rowStartPadding < comfortable.rowStartPadding)
        assertTrue(compact.rowContentSpacing < comfortable.rowContentSpacing)
        assertTrue(compact.headerSectionSpacing < comfortable.headerSectionSpacing)
        assertTrue(compact.skeletonItemCount > comfortable.skeletonItemCount)

        assertTrue(comfortable.showPreview)
        assertFalse(compact.showPreview)
        assertTrue(comfortable.useFolderPill)
        assertFalse(compact.useFolderPill)

        assertTrue(comfortable.minRowHeight >= 48.dp)
        assertTrue(compact.minRowHeight >= 48.dp)
    }

    @Test
    fun `preferences persist compact and comfortable choices in SharedPreferences`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val rawPrefs = context.getSharedPreferences("chat_density_unit_test", Context.MODE_PRIVATE)
        rawPrefs.edit().clear().commit()

        val first = ChatListPreferences.fromSharedPreferences(rawPrefs)
        assertEquals(ChatListDensity.COMFORTABLE, first.currentDensity)
        assertEquals(ChatListDensity.COMFORTABLE, first.density.value)

        first.setDensity(ChatListDensity.COMPACT)
        assertEquals(ChatListDensity.COMPACT, first.currentDensity)
        assertEquals(ChatListDensity.COMPACT, first.density.value)

        val second = ChatListPreferences.fromSharedPreferences(rawPrefs)
        assertEquals(ChatListDensity.COMPACT, second.currentDensity)

        second.setDensity(ChatListDensity.COMFORTABLE)
        first.reload()
        assertEquals(ChatListDensity.COMFORTABLE, first.currentDensity)
    }

    @Test
    fun `shell controller exposes updates and persists chat list density`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbHelper = GravityWellDbHelper(context, File(tempFolder.root, "shell_density.db").absolutePath)
        val cacheStore = OfflineCacheStore(dbHelper)
        val tokenVault = TokenVault(File(tempFolder.root, "density_vault.json"), TestAesGcmEngine())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val prefs = ChatListPreferences.inMemory(ChatListDensity.COMFORTABLE)

        val shell = ShellController(
            cacheStore = cacheStore,
            tokenVault = tokenVault,
            scope = scope,
            autoConnectWebSocket = false,
            initialChatListPreferences = prefs,
        )

        try {
            assertEquals(ChatListDensity.COMFORTABLE, shell.chatListDensity.value)

            shell.setChatListDensity(ChatListDensity.COMPACT)
            assertEquals(ChatListDensity.COMPACT, shell.chatListDensity.value)
            assertEquals(ChatListDensity.COMPACT, prefs.currentDensity)

            shell.toggleChatListDensity()
            assertEquals(ChatListDensity.COMFORTABLE, shell.chatListDensity.value)
            assertEquals(ChatListDensity.COMFORTABLE, prefs.currentDensity)
        } finally {
            shell.shutdown()
            scope.cancel()
            dbHelper.close()
        }
    }
}
