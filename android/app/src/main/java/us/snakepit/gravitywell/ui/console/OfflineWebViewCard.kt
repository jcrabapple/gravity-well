package us.snakepit.gravitywell.ui.console

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.Locale
import us.snakepit.gravitywell.theme.GravityWellTheme

internal const val OFFLINE_WEBVIEW_BASE_URL = "https://appassets.local/"
internal const val OFFLINE_WEBVIEW_HOST = "appassets.local"

internal fun Color.toCssHex(): String =
    String.format(Locale.US, "#%06X", toArgb() and 0xFFFFFF)

internal class OfflineWebViewHeightCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    private val map = object : LinkedHashMap<String, Int>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun get(key: String): Int? = map[key]

    @Synchronized
    fun put(key: String, heightDp: Int) {
        map[key] = heightDp
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 64
    }
}

internal class OfflineWebViewJsBridge(
    private val minHeightDp: Int,
    private val maxHeightDp: Int,
    private val onHeightDp: (Int) -> Unit,
    private val onFailed: () -> Unit,
) {
    @JavascriptInterface
    fun onRendered(heightCssPx: Int) {
        onHeightDp(heightCssPx.coerceIn(minHeightDp, maxHeightDp))
    }

    @JavascriptInterface
    fun onError(message: String) {
        onFailed()
    }
}

internal fun offlineAssetMimeType(path: String): String = when {
    path.endsWith(".js") -> "application/javascript"
    path.endsWith(".css") -> "text/css"
    path.endsWith(".woff2") -> "font/woff2"
    else -> "application/octet-stream"
}

private fun offlineStatusResponse(
    statusCode: Int,
    reasonPhrase: String,
): WebResourceResponse = WebResourceResponse(
    "text/plain",
    "UTF-8",
    statusCode,
    reasonPhrase,
    emptyMap(),
    ByteArrayInputStream(ByteArray(0)),
)

internal fun interceptOfflineWebViewRequest(
    url: Uri?,
    isAllowedAssetPath: (String) -> Boolean,
    openAsset: (String) -> InputStream,
): WebResourceResponse {
    val path = url
        ?.takeIf { it.scheme == "https" && it.host == OFFLINE_WEBVIEW_HOST }
        ?.path
        ?.removePrefix("/")
        ?.takeIf { it.isNotEmpty() && !it.contains("..") }

    if (path != null && isAllowedAssetPath(path)) {
        val mime = offlineAssetMimeType(path)
        return runCatching {
            val stream = openAsset(path)
            WebResourceResponse(
                mime,
                "UTF-8",
                200,
                "OK",
                emptyMap(),
                stream,
            )
        }.getOrElse {
            offlineStatusResponse(404, "Not Found")
        }
    }
    return offlineStatusResponse(403, "Blocked")
}

internal fun createOfflineWebViewClient(
    isAllowedAssetPath: (String) -> Boolean,
    openAsset: (String) -> InputStream,
): WebViewClient = object : WebViewClient() {
    override fun shouldOverrideUrlLoading(
        view: WebView?,
        request: WebResourceRequest?,
    ): Boolean = true

    override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?,
    ): WebResourceResponse = interceptOfflineWebViewRequest(
        url = request?.url,
        isAllowedAssetPath = isAllowedAssetPath,
        openAsset = openAsset,
    )
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun OfflineWebViewHost(
    renderKey: String,
    html: String,
    backgroundColorArgb: Int,
    bridgeName: String,
    minHeightDp: Int,
    maxHeightDp: Int,
    isAllowedAssetPath: (String) -> Boolean,
    onHeightDp: (Int) -> Unit,
    onFailed: () -> Unit,
    modifier: Modifier = Modifier,
    baseUrl: String = OFFLINE_WEBVIEW_BASE_URL,
    zoomable: Boolean = false,
    horizontalScrollBarEnabled: Boolean = true,
    verticalScrollBarEnabled: Boolean = true,
) {
    val latestOnHeightDp by rememberUpdatedState(onHeightDp)
    val latestOnFailed by rememberUpdatedState(onFailed)
    val latestIsAllowedAssetPath by rememberUpdatedState(isAllowedAssetPath)

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(backgroundColorArgb)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    loadsImagesAutomatically = false
                    blockNetworkLoads = true
                    builtInZoomControls = zoomable
                    displayZoomControls = false
                    setSupportZoom(zoomable)
                    useWideViewPort = zoomable
                    loadWithOverviewMode = zoomable
                }
                isHorizontalScrollBarEnabled = horizontalScrollBarEnabled
                isVerticalScrollBarEnabled = verticalScrollBarEnabled
                addJavascriptInterface(
                    OfflineWebViewJsBridge(
                        minHeightDp = minHeightDp,
                        maxHeightDp = maxHeightDp,
                        onHeightDp = { h -> post { latestOnHeightDp(h) } },
                        onFailed = { post { latestOnFailed() } },
                    ),
                    bridgeName,
                )
                webViewClient = createOfflineWebViewClient(
                    isAllowedAssetPath = { path -> latestIsAllowedAssetPath(path) },
                    openAsset = { path -> ctx.assets.open(path) },
                )
                tag = renderKey
                loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", null)
            }
        },
        update = { webView ->
            webView.setBackgroundColor(backgroundColorArgb)
            if (webView.tag != renderKey) {
                webView.tag = renderKey
                webView.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", null)
            }
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.removeJavascriptInterface(bridgeName)
            webView.destroy()
        },
    )
}

@Composable
internal fun OfflineWebViewCard(
    title: String,
    source: String,
    horizontalMargin: Dp,
    heightCache: OfflineWebViewHeightCache,
    defaultHeightDp: Int,
    renderedLabel: String,
    sourceLabel: String,
    copyLabel: String,
    copiedLabel: String,
    clipboardLabel: String,
    actionTextStyle: TextStyle,
    copyTextColor: Color,
    modifier: Modifier = Modifier,
    clipHeaderButtons: Boolean = false,
    extraHeaderActions: @Composable RowScope.(showSource: Boolean, renderFailed: Boolean) -> Unit = { _, _ -> },
    failureBanner: (@Composable () -> Unit)? = null,
    overlay: @Composable (renderFailed: Boolean, onFailed: () -> Unit) -> Unit = { _, _ -> },
    renderedContent: @Composable (modifier: Modifier, onHeightDp: (Int) -> Unit, onFailed: () -> Unit) -> Unit,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val context = LocalContext.current

    var showSource by remember(source) { mutableStateOf(false) }
    var renderFailed by remember(source) { mutableStateOf(false) }
    var copied by remember(source) { mutableStateOf(false) }
    var heightDp by remember(source) {
        mutableIntStateOf(heightCache.get(source) ?: defaultHeightDp)
    }

    Column(
        modifier = modifier
            .padding(horizontal = horizontalMargin)
            .fillMaxWidth()
            .clip(shapes.md)
            .background(colors.stratumWell)
            .border(spacing.hairlineWidth, colors.hairline, shapes.md),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.stratumBase)
                .padding(start = spacing.md, end = spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = type.monoMicro,
                color = colors.signalCyan,
                modifier = Modifier.weight(1f),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!renderFailed) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(
                                minWidth = spacing.touchFloor,
                                minHeight = spacing.touchFloor,
                            )
                            .let { if (clipHeaderButtons) it.clip(shapes.sm) else it }
                            .clickable { showSource = !showSource }
                            .padding(horizontal = spacing.sm),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (showSource) renderedLabel else sourceLabel,
                            style = actionTextStyle,
                            color = colors.inkSecondary,
                        )
                    }
                }
                extraHeaderActions(showSource, renderFailed)
                Box(
                    modifier = Modifier
                        .defaultMinSize(
                            minWidth = spacing.touchFloor,
                            minHeight = spacing.touchFloor,
                        )
                        .let { if (clipHeaderButtons) it.clip(shapes.sm) else it }
                        .clickable {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText(clipboardLabel, source))
                            copied = true
                        }
                        .padding(horizontal = spacing.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (copied) copiedLabel else copyLabel,
                        style = actionTextStyle,
                        color = if (copied) colors.signalEmerald else copyTextColor,
                    )
                }
            }
        }
        HorizontalDivider(color = colors.hairline, thickness = spacing.hairlineWidth)

        if (showSource || renderFailed) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(spacing.md),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (renderFailed) {
                    failureBanner?.invoke()
                }
                Text(
                    text = source,
                    style = type.monoCode,
                    color = colors.inkPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                )
            }
        } else {
            renderedContent(
                Modifier
                    .fillMaxWidth()
                    .height(heightDp.dp),
                { h ->
                    heightCache.put(source, h)
                    heightDp = h
                },
                { renderFailed = true },
            )
        }
    }

    overlay(renderFailed) { renderFailed = true }
}
