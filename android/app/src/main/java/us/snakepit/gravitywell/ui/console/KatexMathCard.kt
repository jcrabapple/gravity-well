package us.snakepit.gravitywell.ui.console

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import us.snakepit.gravitywell.theme.DefaultGravityWellColors
import us.snakepit.gravitywell.theme.GravityWellColors
import us.snakepit.gravitywell.theme.GravityWellTheme

internal object KatexHtmlBuilder {
    const val BASE_URL = "https://appassets.local/"
    const val KATEX_CSS_URL = "https://appassets.local/katex/katex.min.css"
    const val KATEX_JS_URL = "https://appassets.local/katex/katex.min.js"

    private fun Color.toCssHex(): String =
        String.format("#%06X", toArgb() and 0xFFFFFF)

    fun buildOfflineHtml(
        latexSource: String,
        colors: GravityWellColors = DefaultGravityWellColors,
    ): String {
        val safeJsString = Json.encodeToString(latexSource).replace("</", "<\\/")
        val bgHex = colors.stratumWell.toCssHex()
        val inkHex = colors.inkPrimary.toCssHex()
        return """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=3.0, user-scalable=yes" />
              <link rel="stylesheet" href="$KATEX_CSS_URL" />
              <style>
                html, body {
                  margin: 0;
                  padding: 0;
                  background: $bgHex;
                  color: $inkHex;
                  overflow-x: auto;
                  overflow-y: hidden;
                }
                #root {
                  padding: 12px 14px;
                  display: flex;
                  justify-content: center;
                  align-items: center;
                  min-height: 44px;
                  box-sizing: border-box;
                }
                .katex {
                  color: $inkHex;
                  font-size: 1.08em;
                }
                .katex-display {
                  margin: 0;
                }
              </style>
              <script src="$KATEX_JS_URL"></script>
            </head>
            <body>
              <div id="root"></div>
              <script>
                (function () {
                  try {
                    if (!window.katex) {
                      throw new Error('KaTeX engine unavailable');
                    }
                    const src = $safeJsString;
                    const root = document.getElementById('root');
                    window.katex.render(src, root, {
                      displayMode: true,
                      throwOnError: false,
                      strict: false
                    });
                    const rect = root.getBoundingClientRect();
                    const h = Math.ceil(Math.max(rect.height, root.scrollHeight || 0));
                    if (window.KatexBridge && window.KatexBridge.onRendered) {
                      window.KatexBridge.onRendered(h);
                    }
                  } catch (e) {
                    if (window.KatexBridge && window.KatexBridge.onError) {
                      window.KatexBridge.onError(String(e && e.message ? e.message : e));
                    }
                  }
                })();
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}

private class KatexJsBridge(
    private val onHeightDp: (Int) -> Unit,
    private val onFailed: () -> Unit,
) {
    @JavascriptInterface
    fun onRendered(heightCssPx: Int) {
        onHeightDp(heightCssPx.coerceIn(52, 320))
    }

    @JavascriptInterface
    fun onError(message: String) {
        onFailed()
    }
}

private object KatexHeightCache {
    private const val MAX_ENTRIES = 64
    private val map = object : LinkedHashMap<String, Int>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun get(latex: String): Int? = map[latex]

    @Synchronized
    fun put(latex: String, heightDp: Int) {
        map[latex] = heightDp
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun OfflineKatexWebView(
    latex: String,
    onHeightDp: (Int) -> Unit,
    onFailed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val bgArgb = colors.stratumWell.toArgb()
    val renderKey = "${colors.isLight}:${bgArgb}:${colors.inkPrimary.toArgb()}|$latex"
    val html = remember(renderKey) { KatexHtmlBuilder.buildOfflineHtml(latex, colors) }
    val latestOnHeight by rememberUpdatedState(onHeightDp)
    val latestOnFailed by rememberUpdatedState(onFailed)

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(bgArgb)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.loadsImagesAutomatically = false
                settings.blockNetworkLoads = true
                settings.builtInZoomControls = false
                settings.displayZoomControls = false
                isHorizontalScrollBarEnabled = true
                isVerticalScrollBarEnabled = false
                addJavascriptInterface(
                    KatexJsBridge(
                        onHeightDp = { h -> post { latestOnHeight(h) } },
                        onFailed = { post { latestOnFailed() } },
                    ),
                    "KatexBridge",
                )
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val url = request?.url ?: return emptyResponse()
                        val path = url.path.orEmpty().removePrefix("/")
                        if (url.host == "appassets.local" && path.startsWith("katex/")) {
                            val mime = when {
                                path.endsWith(".js") -> "application/javascript"
                                path.endsWith(".css") -> "text/css"
                                path.endsWith(".woff2") -> "font/woff2"
                                else -> "application/octet-stream"
                            }
                            return try {
                                val stream = ctx.assets.open(path)
                                WebResourceResponse(mime, "UTF-8", stream)
                            } catch (_: Exception) {
                                emptyResponse()
                            }
                        }
                        return emptyResponse()
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean = true

                    private fun emptyResponse(): WebResourceResponse =
                        WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                }
                tag = renderKey
                loadDataWithBaseURL(KatexHtmlBuilder.BASE_URL, html, "text/html", "UTF-8", null)
            }
        },
        update = { webView ->
            webView.setBackgroundColor(bgArgb)
            if (webView.tag != renderKey) {
                webView.tag = renderKey
                webView.loadDataWithBaseURL(KatexHtmlBuilder.BASE_URL, html, "text/html", "UTF-8", null)
            }
        },
    )
}

@Composable
fun KatexMathCard(
    latex: String,
    horizontalMargin: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val context = LocalContext.current

    var showSource by remember(latex) { mutableStateOf(false) }
    var renderFailed by remember(latex) { mutableStateOf(false) }
    var copied by remember(latex) { mutableStateOf(false) }
    var heightDp by remember(latex) {
        mutableIntStateOf(KatexHeightCache.get(latex) ?: 72)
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
                text = "math",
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
                            .clip(shapes.sm)
                            .clickable { showSource = !showSource }
                            .padding(horizontal = spacing.sm),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (showSource) "Rendered" else "Source",
                            style = type.labelSmallUi,
                            color = colors.inkSecondary,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .defaultMinSize(
                            minWidth = spacing.touchFloor,
                            minHeight = spacing.touchFloor,
                        )
                        .clip(shapes.sm)
                        .clickable {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("LaTeX math", latex))
                            copied = true
                        }
                        .padding(horizontal = spacing.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (copied) "Copied" else "Copy",
                        style = type.labelSmallUi,
                        color = if (copied) colors.signalEmerald else colors.inkSecondary,
                    )
                }
            }
        }
        HorizontalDivider(color = colors.hairline, thickness = spacing.hairlineWidth)

        if (showSource || renderFailed) {
            val codeScrollState = rememberScrollState()
            Text(
                text = latex,
                style = type.monoCode,
                color = colors.inkPrimary,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(codeScrollState)
                    .padding(spacing.md),
            )
        } else {
            OfflineKatexWebView(
                latex = latex,
                onHeightDp = { h ->
                    KatexHeightCache.put(latex, h)
                    heightDp = h
                },
                onFailed = { renderFailed = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heightDp.dp),
            )
        }
    }
}
