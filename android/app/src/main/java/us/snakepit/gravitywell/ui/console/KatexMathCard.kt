package us.snakepit.gravitywell.ui.console

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import us.snakepit.gravitywell.theme.DefaultGravityWellColors
import us.snakepit.gravitywell.theme.GravityWellColors
import us.snakepit.gravitywell.theme.GravityWellTheme

internal object KatexHtmlBuilder {
    const val BASE_URL = OFFLINE_WEBVIEW_BASE_URL
    const val KATEX_CSS_URL = "https://appassets.local/katex/katex.min.css"
    const val KATEX_JS_URL = "https://appassets.local/katex/katex.min.js"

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

private val KatexHeightCache = OfflineWebViewHeightCache()

internal fun isAllowedKatexAssetPath(assetPath: String): Boolean =
    assetPath.startsWith("katex/")

@Composable
fun KatexMathCard(
    latex: String,
    horizontalMargin: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val bgArgb = colors.stratumWell.toArgb()
    val renderKey = "${colors.isLight}:${bgArgb}:${colors.inkPrimary.toArgb()}|$latex"
    val html = remember(renderKey) { KatexHtmlBuilder.buildOfflineHtml(latex, colors) }

    OfflineWebViewCard(
        title = "math",
        source = latex,
        horizontalMargin = horizontalMargin,
        heightCache = KatexHeightCache,
        defaultHeightDp = 72,
        renderedLabel = "Rendered",
        sourceLabel = "Source",
        copyLabel = "Copy",
        copiedLabel = "Copied",
        clipboardLabel = "LaTeX math",
        actionTextStyle = type.labelSmallUi,
        copyTextColor = colors.inkSecondary,
        clipHeaderButtons = true,
        modifier = modifier,
    ) { webViewModifier, onHeightDp, onFailed ->
        OfflineWebViewHost(
            renderKey = renderKey,
            html = html,
            backgroundColorArgb = bgArgb,
            bridgeName = "KatexBridge",
            minHeightDp = 52,
            maxHeightDp = 320,
            isAllowedAssetPath = ::isAllowedKatexAssetPath,
            onHeightDp = onHeightDp,
            onFailed = onFailed,
            modifier = webViewModifier,
            baseUrl = KatexHtmlBuilder.BASE_URL,
            zoomable = false,
            horizontalScrollBarEnabled = true,
            verticalScrollBarEnabled = false,
        )
    }
}
