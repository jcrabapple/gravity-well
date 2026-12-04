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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.ByteArrayInputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import us.snakepit.gravitywell.theme.DefaultGravityWellColors
import us.snakepit.gravitywell.theme.GravityWellColors
import us.snakepit.gravitywell.theme.GravityWellTheme

internal object MermaidHtmlBuilder {
    const val BASE_URL = "https://appassets.local/"
    const val MERMAID_ASSET_URL = "https://appassets.local/mermaid.min.js"

    private fun Color.toCssHex(): String =
        String.format("#%06X", toArgb() and 0xFFFFFF)

    fun buildOfflineHtml(
        diagramSource: String,
        colors: GravityWellColors = DefaultGravityWellColors,
    ): String {
        val safeJsString = Json.encodeToString(diagramSource).replace("</", "<\\/")
        val bgHex = colors.stratumWell.toCssHex()
        val inkHex = colors.inkPrimary.toCssHex()
        val primaryFill = colors.stratumRaised.toCssHex()
        val accentHex = colors.signalCyan.toCssHex()
        val lineHex = colors.inkSecondary.toCssHex()
        val secondaryFill = colors.stratumBase.toCssHex()
        val tertiaryFill = colors.chassisVoid.toCssHex()
        val mermaidTheme = if (colors.isLight) "default" else "dark"
        val darkModeBool = if (colors.isLight) "false" else "true"
        return """
            <!DOCTYPE html>
            <html>
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=4.0, user-scalable=yes" />
              <style>
                html, body {
                  margin: 0;
                  padding: 0;
                  background: $bgHex;
                  color: $inkHex;
                  font-family: -apple-system, Roboto, sans-serif;
                  overflow: auto;
                }
                #root {
                  padding: 12px;
                  display: flex;
                  justify-content: center;
                  align-items: flex-start;
                  min-height: 80px;
                }
                #root svg {
                  max-width: 100%;
                  height: auto;
                }
              </style>
              <script src="$MERMAID_ASSET_URL"></script>
            </head>
            <body>
              <div id="root"></div>
              <script>
                (async function () {
                  try {
                    if (!window.mermaid) {
                      throw new Error('Mermaid engine unavailable');
                    }
                    window.mermaid.initialize({
                      startOnLoad: false,
                      theme: '$mermaidTheme',
                      securityLevel: 'strict',
                      fontFamily: 'Roboto, sans-serif',
                      themeVariables: {
                        darkMode: $darkModeBool,
                        background: '$bgHex',
                        primaryColor: '$primaryFill',
                        primaryBorderColor: '$accentHex',
                        primaryTextColor: '$inkHex',
                        lineColor: '$lineHex',
                        secondaryColor: '$secondaryFill',
                        tertiaryColor: '$tertiaryFill'
                      }
                    });
                    const src = $safeJsString;
                    const res = await window.mermaid.render('gw_mmd_svg', src);
                    const root = document.getElementById('root');
                    root.innerHTML = res.svg;
                    const rect = root.getBoundingClientRect();
                    const h = Math.ceil(Math.max(rect.height, root.scrollHeight || 0));
                    if (window.MermaidBridge && window.MermaidBridge.onRendered) {
                      window.MermaidBridge.onRendered(h);
                    }
                  } catch (e) {
                    if (window.MermaidBridge && window.MermaidBridge.onError) {
                      window.MermaidBridge.onError(String(e && e.message ? e.message : e));
                    }
                  }
                })();
              </script>
            </body>
            </html>
        """.trimIndent()
    }
}

private class MermaidJsBridge(
    private val onHeightDp: (Int) -> Unit,
    private val onFailed: () -> Unit,
) {
    @JavascriptInterface
    fun onRendered(heightCssPx: Int) {
        onHeightDp(heightCssPx.coerceIn(140, 440))
    }

    @JavascriptInterface
    fun onError(message: String) {
        onFailed()
    }
}

private object MermaidHeightCache {
    private const val MAX_ENTRIES = 64
    private val map = object : LinkedHashMap<String, Int>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>?): Boolean =
            size > MAX_ENTRIES
    }

    @Synchronized
    fun get(code: String): Int? = map[code]

    @Synchronized
    fun put(code: String, heightDp: Int) {
        map[code] = heightDp
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun OfflineMermaidWebView(
    code: String,
    zoomable: Boolean,
    onHeightDp: (Int) -> Unit,
    onFailed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val bgArgb = colors.stratumWell.toArgb()
    val renderKey = "${colors.isLight}:${bgArgb}:${colors.signalCyan.toArgb()}|$code"
    val html = remember(renderKey) { MermaidHtmlBuilder.buildOfflineHtml(code, colors) }
    val latestOnHeightDp by rememberUpdatedState(onHeightDp)
    val latestOnFailed by rememberUpdatedState(onFailed)
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(bgArgb)
                settings.apply {
                    javaScriptEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    domStorageEnabled = false
                    blockNetworkLoads = true
                    builtInZoomControls = zoomable
                    displayZoomControls = false
                    setSupportZoom(zoomable)
                    useWideViewPort = zoomable
                    loadWithOverviewMode = zoomable
                }
                addJavascriptInterface(
                    MermaidJsBridge(
                        onHeightDp = { h -> post { latestOnHeightDp(h) } },
                        onFailed = { post { latestOnFailed() } },
                    ),
                    "MermaidBridge",
                )
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean = true

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse {
                        val url = request?.url?.toString().orEmpty()
                        if (url == MermaidHtmlBuilder.MERMAID_ASSET_URL) {
                            return runCatching {
                                val stream = ctx.assets.open("mermaid.min.js")
                                WebResourceResponse(
                                    "application/javascript",
                                    "utf-8",
                                    stream,
                                )
                            }.getOrElse {
                                WebResourceResponse(
                                    "text/plain",
                                    "utf-8",
                                    404,
                                    "Not Found",
                                    emptyMap(),
                                    ByteArrayInputStream(ByteArray(0)),
                                )
                            }
                        }
                        return WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            403,
                            "Blocked",
                            emptyMap(),
                            ByteArrayInputStream(ByteArray(0)),
                        )
                    }
                }
                tag = renderKey
                loadDataWithBaseURL(MermaidHtmlBuilder.BASE_URL, html, "text/html", "utf-8", null)
            }
        },
        update = { webView ->
            webView.setBackgroundColor(bgArgb)
            if (webView.tag != renderKey) {
                webView.tag = renderKey
                webView.loadDataWithBaseURL(MermaidHtmlBuilder.BASE_URL, html, "text/html", "utf-8", null)
            }
        },
        onRelease = { webView ->
            webView.stopLoading()
            webView.removeJavascriptInterface("MermaidBridge")
            webView.destroy()
        },
    )
}

@Composable
fun MermaidDiagramCard(
    code: String,
    horizontalMargin: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val shapes = GravityWellTheme.shapes
    val spacing = GravityWellTheme.spacing
    val context = LocalContext.current

    var showSource by remember(code) { mutableStateOf(false) }
    var renderFailed by remember(code) { mutableStateOf(false) }
    var renderedHeightDp by remember(code) { mutableIntStateOf(MermaidHeightCache.get(code) ?: 220) }
    var copied by remember(code) { mutableStateOf(false) }
    var fullscreenOpen by remember(code) { mutableStateOf(false) }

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
                text = "mermaid",
                style = type.monoMicro,
                color = colors.signalCyan,
                modifier = Modifier.weight(1f),
            )
            if (!renderFailed) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                        .clickable { showSource = !showSource }
                        .padding(horizontal = spacing.sm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (showSource) "DIAGRAM" else "SOURCE",
                        style = type.monoMicro,
                        color = colors.inkSecondary,
                    )
                }
                if (!showSource) {
                    IconButton(
                        onClick = { fullscreenOpen = true },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.OpenInFull,
                            contentDescription = "Expand diagram",
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = spacing.touchFloor, minHeight = spacing.touchFloor)
                    .clickable {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Mermaid diagram", code))
                        copied = true
                    }
                    .padding(horizontal = spacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (copied) "COPIED" else "COPY",
                    style = type.monoMicro,
                    color = if (copied) colors.signalEmerald else colors.signalCyan,
                )
            }
        }
        HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)

        if (showSource || renderFailed) {
            Column(modifier = Modifier.padding(spacing.md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (renderFailed) {
                    Text(
                        text = "Diagram preview unavailable — showing Mermaid source.",
                        style = type.monoMicro,
                        color = colors.signalAmber,
                    )
                }
                Text(
                    text = code,
                    style = type.monoCode,
                    color = colors.inkPrimary,
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                )
            }
        } else {
            OfflineMermaidWebView(
                code = code,
                zoomable = false,
                onHeightDp = { h ->
                    MermaidHeightCache.put(code, h)
                    renderedHeightDp = h
                },
                onFailed = { renderFailed = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(renderedHeightDp.dp),
            )
        }
    }

    if (fullscreenOpen && !renderFailed) {
        Dialog(
            onDismissRequest = { fullscreenOpen = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.chassisVoid)
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.stratumBase)
                        .padding(horizontal = spacing.md, vertical = spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Mermaid Diagram (pinch to zoom)", style = type.titleBar, color = colors.inkPrimary)
                    IconButton(onClick = { fullscreenOpen = false }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close diagram", tint = colors.inkPrimary)
                    }
                }
                HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                OfflineMermaidWebView(
                    code = code,
                    zoomable = true,
                    onHeightDp = {},
                    onFailed = { fullscreenOpen = false; renderFailed = true },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
        }
    }
}
