package com.aurora.player.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.aurora.player.data.Settings
import com.aurora.player.ui.player.BarSlider
import com.aurora.player.ui.player.Pill
import com.aurora.player.ui.screens.ChipRow
import com.aurora.player.ui.screens.Divider
import com.aurora.player.ui.screens.Page
import com.aurora.player.ui.screens.Section
import com.aurora.player.ui.screens.SettingRow
import com.aurora.player.ui.screens.SwitchRow
import com.aurora.player.ui.theme.AuroraTheme
import kotlinx.coroutines.delay

/** Widget look: style, transparency, cover, lyrics — with a live preview of the real widget. */
@Composable
fun ColumnScope.WidgetSettingsContent() {
    val context = LocalContext.current
    val style by Settings.widgetStyle.collectAsState()
    val opacity by Settings.widgetOpacity.collectAsState()
    val lyrics by Settings.widgetLyrics.collectAsState()
    val cover by Settings.widgetCover.collectAsState()
    var artTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { PlayerWidget.preloadArt(context); delay(700); artTick++ }
    LaunchedEffect(style, opacity, lyrics, cover) { PlayerWidget.refresh(context) }

    // Preview over a stand-in wallpaper so transparency is visible.
    Box(
        Modifier
            .fillMaxWidth()
            .height(250.dp)
            .clip(RoundedCornerShape(28.dp))
    ) {
        Image(
            painterResource(com.aurora.player.R.drawable.ic_launcher_bg), null,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    androidx.compose.ui.graphics.Brush.linearGradient(
                        listOf(Color(0xFF2B1B3D), Color(0xFFB2452E), Color(0xFF14202E))
                    )
                )
        )
        key4(style, opacity, lyrics, cover, artTick) {
            AndroidView(
                factory = { FrameLayout(it) },
                update = { frame ->
                    frame.removeAllViews()
                    runCatching { frame.addView(PlayerWidget.preview(frame.context, large = true).apply(frame.context, frame)) }
                },
                modifier = Modifier.fillMaxSize().padding(14.dp),
            )
        }
    }

    Section("Background") {
        SettingRow("Style", null, Icons.Rounded.Palette)
        ChipRow(Settings.WidgetStyle.entries.map { it to it.label }, style, Settings::setWidgetStyle)
        Divider()
        SettingRow("Opacity", if (opacity == 0) "Fully transparent" else "$opacity%", Icons.Rounded.Opacity)
        BarSlider(
            value = opacity / 100f,
            onValueChange = { Settings.setWidgetOpacity((it * 20).toInt() * 5) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
    }
    Section("Show") {
        SwitchRow("Album cover", null, Icons.Rounded.Image, cover, Settings::setWidgetCover)
        Divider()
        SwitchRow("Live lyrics", "Current and next line while a song plays", Icons.Rounded.Lyrics, lyrics, Settings::setWidgetLyrics)
    }
    Text(
        "Tip: long-press the widget on your home screen to resize it. One row tall gives a compact player.",
        color = Color.White.copy(alpha = 0.5f), modifier = Modifier.padding(8.dp),
    )
}

@Composable
private fun key4(a: Any, b: Any, c: Any, d: Any, e: Any, content: @Composable () -> Unit) =
    androidx.compose.runtime.key(a, b, c, d, e) { content() }

@Composable
fun WidgetSettingsPage(onBack: () -> Unit) {
    Page("Widget", onBack) { WidgetSettingsContent() }
}

/** Opened by the launcher when the widget is added or reconfigured (long-press → settings). */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Settings.init(this)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(Activity.RESULT_OK, result)
        setContent {
            AuroraTheme {
                Page("Widget", onBack = { finishDone() }) {
                    WidgetSettingsContent()
                    Box(Modifier.padding(top = 16.dp)) { Pill("Done") { finishDone() } }
                }
            }
        }
    }

    private fun finishDone() {
        PlayerWidget.refresh(this)
        finish()
    }
}
