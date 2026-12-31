package us.snakepit.gravitywell.ui.console

import android.net.Uri
import android.webkit.WebResourceRequest
import androidx.compose.ui.graphics.Color
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OfflineWebViewCardTest {

    @Test
    fun `Color toCssHex formats RGB uppercase hex and strips alpha channel`() {
        assertEquals("#000000", Color.Black.toCssHex())
        assertEquals("#FFFFFF", Color.White.toCssHex())
        assertEquals("#0B57D0", Color(0xFF0B57D0).toCssHex())
        assertEquals("#8AB4F8", Color(0x808AB4F8).toCssHex())
        assertEquals("#00050F", Color(0x0000050F).toCssHex())
    }

    @Test
    fun `OfflineWebViewHeightCache evicts least recently used entry beyond capacity`() {
        val smallCache = OfflineWebViewHeightCache(maxEntries = 3)
        smallCache.put("a", 100)
        smallCache.put("b", 120)
        smallCache.put("c", 140)

        // Access "a" so "b" becomes least recently used.
        assertEquals(100, smallCache.get("a"))

        smallCache.put("d", 160)
        assertNull(smallCache.get("b"))
        assertEquals(100, smallCache.get("a"))
        assertEquals(140, smallCache.get("c"))
        assertEquals(160, smallCache.get("d"))

        // Verify default 64-entry capacity and isolation between separate instances.
        val cacheOne = OfflineWebViewHeightCache()
        val cacheTwo = OfflineWebViewHeightCache()
        for (i in 0 until 65) {
            cacheOne.put("entry-$i", 80 + i)
        }
        cacheTwo.put("entry-0", 220)

        assertNull(cacheOne.get("entry-0"))
        assertEquals(81, cacheOne.get("entry-1"))
        assertEquals(144, cacheOne.get("entry-64"))
        assertEquals(220, cacheTwo.get("entry-0"))
    }

    @Test
    fun `OfflineWebViewJsBridge clamps rendered height and reports errors`() {
        val heights = mutableListOf<Int>()
        var failures = 0
        val bridge = OfflineWebViewJsBridge(
            minHeightDp = 52,
            maxHeightDp = 320,
            onHeightDp = { heights += it },
            onFailed = { failures += 1 },
        )

        bridge.onRendered(10)
        bridge.onRendered(150)
        bridge.onRendered(900)
        bridge.onError("syntax error")

        assertEquals(listOf(52, 150, 320), heights)
        assertEquals(1, failures)
    }

    @Test
    fun `interceptOfflineWebViewRequest serves allowed KaTeX and Mermaid assets with expected MIME types`() {
        val fakeAssets = mapOf(
            "katex/katex.min.js" to "/* katex js */",
            "katex/katex.min.css" to "/* katex css */",
            "katex/fonts/KaTeX_Main-Regular.woff2" to "font-bytes",
            "mermaid.min.js" to "/* mermaid js */",
        )
        val openAsset: (String) -> ByteArrayInputStream = { path ->
            val content = fakeAssets[path] ?: throw FileNotFoundException(path)
            ByteArrayInputStream(content.toByteArray())
        }

        val katexJs = interceptOfflineWebViewRequest(
            url = Uri.parse(KatexHtmlBuilder.KATEX_JS_URL),
            isAllowedAssetPath = ::isAllowedKatexAssetPath,
            openAsset = openAsset,
        )
        assertEquals(200, katexJs.statusCode)
        assertEquals("application/javascript", katexJs.mimeType)
        assertEquals("/* katex js */", katexJs.data.bufferedReader().readText())

        val katexCss = interceptOfflineWebViewRequest(
            url = Uri.parse(KatexHtmlBuilder.KATEX_CSS_URL),
            isAllowedAssetPath = ::isAllowedKatexAssetPath,
            openAsset = openAsset,
        )
        assertEquals(200, katexCss.statusCode)
        assertEquals("text/css", katexCss.mimeType)

        val katexFont = interceptOfflineWebViewRequest(
            url = Uri.parse("https://appassets.local/katex/fonts/KaTeX_Main-Regular.woff2"),
            isAllowedAssetPath = ::isAllowedKatexAssetPath,
            openAsset = openAsset,
        )
        assertEquals(200, katexFont.statusCode)
        assertEquals("font/woff2", katexFont.mimeType)

        val mermaidJs = interceptOfflineWebViewRequest(
            url = Uri.parse(MermaidHtmlBuilder.MERMAID_ASSET_URL),
            isAllowedAssetPath = ::isAllowedMermaidAssetPath,
            openAsset = openAsset,
        )
        assertEquals(200, mermaidJs.statusCode)
        assertEquals("application/javascript", mermaidJs.mimeType)
        assertEquals("/* mermaid js */", mermaidJs.data.bufferedReader().readText())
    }

    @Test
    fun `interceptOfflineWebViewRequest returns 404 for missing allowed assets and 403 for blocked URLs`() {
        val missingAssetOpener: (String) -> ByteArrayInputStream = { path ->
            throw FileNotFoundException(path)
        }

        val missingKatex = interceptOfflineWebViewRequest(
            url = Uri.parse("https://appassets.local/katex/missing.css"),
            isAllowedAssetPath = ::isAllowedKatexAssetPath,
            openAsset = missingAssetOpener,
        )
        assertEquals(404, missingKatex.statusCode)
        assertEquals("Not Found", missingKatex.reasonPhrase)

        val missingMermaid = interceptOfflineWebViewRequest(
            url = Uri.parse(MermaidHtmlBuilder.MERMAID_ASSET_URL),
            isAllowedAssetPath = ::isAllowedMermaidAssetPath,
            openAsset = missingAssetOpener,
        )
        assertEquals(404, missingMermaid.statusCode)
        assertEquals("Not Found", missingMermaid.reasonPhrase)

        // Cross-renderer assets, external hosts, non-HTTPS, path traversal, and null URLs must return 403.
        val blockedUrls = listOf(
            null,
            Uri.parse("https://example.com/mermaid.min.js"),
            Uri.parse("http://appassets.local/mermaid.min.js"),
            Uri.parse("https://appassets.local/katex/katex.min.js"),
            Uri.parse("https://appassets.local/katex/../mermaid.min.js"),
            Uri.parse("file:///android_asset/mermaid.min.js"),
        )
        for (url in blockedUrls) {
            val response = interceptOfflineWebViewRequest(
                url = url,
                isAllowedAssetPath = ::isAllowedMermaidAssetPath,
                openAsset = { ByteArrayInputStream(ByteArray(0)) },
            )
            assertEquals("Expected 403 for $url", 403, response.statusCode)
            assertEquals("Blocked", response.reasonPhrase)
        }

        val katexTraversal = interceptOfflineWebViewRequest(
            url = Uri.parse("https://appassets.local/katex/../secret.txt"),
            isAllowedAssetPath = ::isAllowedKatexAssetPath,
            openAsset = { ByteArrayInputStream(ByteArray(0)) },
        )
        assertEquals(403, katexTraversal.statusCode)
    }

    @Test
    fun `createOfflineWebViewClient always overrides URL loading and delegates request interception`() {
        val client = createOfflineWebViewClient(
            isAllowedAssetPath = ::isAllowedMermaidAssetPath,
            openAsset = { ByteArrayInputStream("ok".toByteArray()) },
        )
        val externalRequest = fakeRequest(Uri.parse("https://evil.example/payload.js"))
        assertTrue(client.shouldOverrideUrlLoading(null, externalRequest))

        val blocked = client.shouldInterceptRequest(null, externalRequest)
        assertEquals(403, blocked!!.statusCode)
    }

    private fun fakeRequest(uri: Uri): WebResourceRequest = object : WebResourceRequest {
        override fun getUrl(): Uri = uri
        override fun isForMainFrame(): Boolean = false
        override fun isRedirect(): Boolean = false
        override fun hasGesture(): Boolean = false
        override fun getMethod(): String = "GET"
        override fun getRequestHeaders(): MutableMap<String, String> = mutableMapOf()
    }
}
