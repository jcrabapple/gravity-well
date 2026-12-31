package us.snakepit.gravitywell.service

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Parcelable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34])
class ShareIntentParserTest {

    @Test
    fun `extract handles ACTION_SEND with valid external content EXTRA_STREAM URI`() {
        val externalUri = Uri.parse("content://com.example.photos/item/123")
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, externalUri)
        }

        val payload = ShareIntentParser.extract(intent)

        assertNotNull(payload)
        assertEquals(listOf(externalUri), payload!!.uris)
        assertEquals("", payload.text)
        assertNull(payload.subject)
    }

    @Test
    fun `extract ignores non-Uri EXTRA_STREAM extras for ACTION_SEND`() {
        val parcelableExtraIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, ComponentName("com.example", "com.example.FakeActivity"))
        }
        assertNull(ShareIntentParser.extract(parcelableExtraIntent))

        val stringExtraIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, "not-a-uri")
        }
        assertNull(ShareIntentParser.extract(stringExtraIntent))

        val nonUriStreamWithTextIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "Shared note")
            putExtra(Intent.EXTRA_STREAM, ComponentName("com.example", "com.example.FakeActivity"))
        }
        val payload = ShareIntentParser.extract(nonUriStreamWithTextIntent)
        assertNotNull(payload)
        assertEquals("Shared note", payload!!.text)
        assertTrue(payload.uris.isEmpty())
    }

    @Test
    fun `extract handles ACTION_SEND_MULTIPLE with mixed valid URIs and non-Uri parcelables`() {
        val validUri1 = Uri.parse("content://com.example.photos/item/1")
        val validUri2 = Uri.parse("content://com.example.photos/item/2")
        val mixedExtras = arrayListOf<Parcelable>(
            validUri1,
            ComponentName("com.example", "com.example.FakeActivity"),
            validUri2,
        )
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, mixedExtras)
        }

        val payload = ShareIntentParser.extract(intent)

        assertNotNull(payload)
        assertEquals(listOf(validUri1, validUri2), payload!!.uris)
    }
}
