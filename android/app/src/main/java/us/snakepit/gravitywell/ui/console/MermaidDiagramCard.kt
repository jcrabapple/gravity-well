package us.snakepit.gravitywell.ui.console

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import us.snakepit.gravitywell.theme.DefaultGravityWellColors
import us.snakepit.gravitywell.theme.GravityWellColors
import us.snakepit.gravitywell.theme.GravityWellTheme

internal object MermaidHtmlBuilder {
    const val BASE_URL = OFFLINE_WEBVIEW_BASE_URL
    const val MERMAID_ASSET_URL = "https://appassets.local/mermaid.min.js"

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

private val MermaidHeightCache = OfflineWebViewHeightCache()

internal fun isAllowedMermaidAssetPath(assetPath: String): Boolean =
    assetPath == "mermaid.min.js"

@Composable
fun MermaidDiagramCard(
    code: String,
    horizontalMargin: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = GravityWellTheme.colors
    val type = GravityWellTheme.typography
    val spacing = GravityWellTheme.spacing
    val bgArgb = colors.stratumWell.toArgb()
    val renderKey = "${colors.isLight}:${bgArgb}:${colors.signalCyan.toArgb()}|$code"
    val html = remember(renderKey) { MermaidHtmlBuilder.buildOfflineHtml(code, colors) }

    var fullscreenOpen by remember(code) { mutableStateOf(false) }

    OfflineWebViewCard(
        title = "mermaid",
        source = code,
        horizontalMargin = horizontalMargin,
        heightCache = MermaidHeightCache,
        defaultHeightDp = 220,
        renderedLabel = "DIAGRAM",
        sourceLabel = "SOURCE",
        copyLabel = "COPY",
        copiedLabel = "COPIED",
        clipboardLabel = "Mermaid diagram",
        actionTextStyle = type.monoMicro,
        copyTextColor = colors.signalCyan,
        modifier = modifier,
        extraHeaderActions = { showSource, renderFailed ->
            if (!renderFailed && !showSource) {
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
        },
        failureBanner = {
            Text(
                text = "Diagram preview unavailable — showing Mermaid source.",
                style = type.monoMicro,
                color = colors.signalAmber,
            )
        },
        overlay = { renderFailed, onFailed ->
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
                            Text(
                                "Mermaid Diagram (pinch to zoom)",
                                style = type.titleBar,
                                color = colors.inkPrimary,
                            )
                            IconButton(onClick = { fullscreenOpen = false }) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "Close diagram",
                                    tint = colors.inkPrimary,
                                )
                            }
                        }
                        HorizontalDivider(thickness = spacing.hairlineWidth, color = colors.hairline)
                        OfflineWebViewHost(
                            renderKey = renderKey,
                            html = html,
                            backgroundColorArgb = bgArgb,
                            bridgeName = "MermaidBridge",
                            minHeightDp = 140,
                            maxHeightDp = 440,
                            isAllowedAssetPath = ::isAllowedMermaidAssetPath,
                            onHeightDp = {},
                            onFailed = {
                                fullscreenOpen = false
                                onFailed()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            baseUrl = MermaidHtmlBuilder.BASE_URL,
                            zoomable = true,
                        )
                    }
                }
            }
        },
    ) { webViewModifier, onHeightDp, onFailed ->
        OfflineWebViewHost(
            renderKey = renderKey,
            html = html,
            backgroundColorArgb = bgArgb,
            bridgeName = "MermaidBridge",
            minHeightDp = 140,
            maxHeightDp = 440,
            isAllowedAssetPath = ::isAllowedMermaidAssetPath,
            onHeightDp = onHeightDp,
            onFailed = onFailed,
            modifier = webViewModifier,
            baseUrl = MermaidHtmlBuilder.BASE_URL,
            zoomable = false,
        )
    }
}
