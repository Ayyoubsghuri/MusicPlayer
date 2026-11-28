package com.aurora.player.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aurora.player.data.Settings
import com.aurora.player.playback.AudioFx
import com.aurora.player.ui.theme.Mono
import com.aurora.player.ui.theme.Palette
import kotlin.math.roundToInt

@Composable
fun EqualizerScreen(onBack: () -> Unit) {
    val info by AudioFx.info.collectAsState()
    val levels by AudioFx.levels.collectAsState()
    val device by AudioFx.device.collectAsState()
    val enabled by Settings.eqEnabled.collectAsState()

    Page("Equalizer", onBack) {
        Section("Output") {
            SettingRow("Saved for: $device", "Each speaker / headphone keeps its own sound. It switches automatically.", Icons.Rounded.Headphones)
            Divider()
            SwitchRow("Equalizer on", null, null, enabled, Settings::setEqEnabled)
        }
        val eq = info
        if (eq == null) {
            Text(
                "Start playing a song once to load the equalizer for this phone.",
                color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(16.dp),
            )
            return@Page
        }
        Section("Presets") {
            ChipRow(AudioFx.presets.keys.map { it to it }, null, { AudioFx.applyPreset(it); Settings.setEqEnabled(true) })
        }
        Section("Bands") {
            val alpha = if (enabled) 1f else 0.45f
            Box(Modifier.fillMaxWidth().height(300.dp).padding(horizontal = 8.dp, vertical = 14.dp)) {
                // smooth curve through the band levels
                Canvas(Modifier.fillMaxSize().padding(top = 26.dp, bottom = 30.dp)) {
                    if (levels.size < 2) return@Canvas
                    val n = levels.size
                    val colW = size.width / n
                    fun y(mb: Int) = size.height * (1f - (mb - eq.minMb).toFloat() / (eq.maxMb - eq.minMb))
                    val pts = levels.mapIndexed { i, mb -> Offset(colW * (i + 0.5f), y(mb)) }
                    val path = Path().apply {
                        moveTo(pts[0].x, pts[0].y)
                        for (i in 1 until pts.size) {
                            val a = pts[i - 1]; val b = pts[i]
                            val mx = (a.x + b.x) / 2
                            cubicTo(mx, a.y, mx, b.y, b.x, b.y)
                        }
                    }
                    drawLine(Color.White.copy(alpha = 0.12f), Offset(0f, y(0)), Offset(size.width, y(0)), 2f)
                    drawPath(path, Palette.Accent.copy(alpha = 0.9f * alpha), style = Stroke(width = 6f))
                }
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    levels.forEachIndexed { i, mb ->
                        BandSlider(
                            label = eq.centerHz.getOrNull(i)?.let { if (it >= 1000) "${it / 1000}k" else "$it" } ?: "",
                            value = mb, min = eq.minMb, max = eq.maxMb, alpha = alpha,
                            onChange = { AudioFx.setLevel(i, it); if (!enabled) Settings.setEqEnabled(true) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BandSlider(label: String, value: Int, min: Int, max: Int, alpha: Float, onChange: (Int) -> Unit) {
    Column(Modifier.width(44.dp).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("%+.0f".format(value / 100f), style = TextStyle(fontFamily = Mono, fontSize = 11.sp), color = Color.White.copy(alpha = 0.7f * alpha))
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .width(44.dp)
                .padding(vertical = 8.dp)
                .pointerInput(min, max) {
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val f = 1f - (change.position.y / size.height).coerceIn(0f, 1f)
                        val step = ((min + f * (max - min)) / 50f).roundToInt() * 50
                        onChange(step.coerceIn(min, max))
                    }
                },
            contentAlignment = Alignment.BottomCenter,
        ) {
            val f = (value - min).toFloat() / (max - min)
            Box(Modifier.width(8.dp).fillMaxSize().clip(CircleShape).background(Color.White.copy(alpha = 0.10f)))
            Box(
                Modifier
                    .width(8.dp)
                    .height(maxHeight * f)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = alpha), Palette.Accent.copy(alpha = alpha))))
            )
            Box(
                Modifier
                    .padding(bottom = (maxHeight * f - 12.dp).coerceAtLeast(0.dp))
                    .width(26.dp)
                    .height(24.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = alpha))
            )
        }
        Text(label, style = TextStyle(fontFamily = Mono, fontSize = 11.sp), color = Color.White.copy(alpha = 0.6f))
    }
}
