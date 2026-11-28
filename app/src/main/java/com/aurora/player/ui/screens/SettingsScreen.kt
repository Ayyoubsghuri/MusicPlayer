package com.aurora.player.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.CopyAll
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.aurora.player.data.Settings
import com.aurora.player.ui.player.BarSlider
import java.time.LocalDate

@Composable
fun SettingsScreen(
    coverProgress: String?,
    onBack: () -> Unit,
    onEqualizer: () -> Unit,
    onStats: () -> Unit,
    onRescan: () -> Unit,
    onFetchCovers: () -> Unit,
    onExport: (android.net.Uri) -> Unit,
    onImport: (android.net.Uri) -> Unit,
    onDuplicates: () -> Unit = {},
    onWidget: () -> Unit = {},
    onTranslationChanged: () -> Unit = {},
) {
    val crossfade by Settings.crossfadeMs.collectAsState()
    val leveling by Settings.leveling.collectAsState()
    val minDur by Settings.minDurationSec.collectAsState()
    val hideVoice by Settings.hideVoiceNotes.collectAsState()
    val expanded by Settings.expandedCard.collectAsState()
    val animatedArt by Settings.animatedArt.collectAsState()
    val translation by Settings.showTranslation.collectAsState()
    val eqOn by Settings.eqEnabled.collectAsState()
    val lyricFont by Settings.lyricFont.collectAsState()
    val lyricSize by Settings.lyricSize.collectAsState()
    val lyricColor by Settings.lyricColor.collectAsState()
    val smartFade by Settings.smartCrossfade.collectAsState()
    val skipS by Settings.skipSeconds.collectAsState()
    val autoTr by Settings.autoTranslate.collectAsState()
    val trTo by Settings.translateTo.collectAsState()

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(onExport) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(onImport) }

    Page("Settings", onBack) {
        Section("Playback") {
            SettingRow(
                "Fade between songs",
                if (crossfade == 0) "Off — songs play gapless, back to back" else "Fade out & in over ${crossfade / 1000f}s",
                Icons.Rounded.SwapHoriz,
            )
            BarSlider(
                value = crossfade / 12_000f,
                onValueChange = { Settings.setCrossfade(((it * 12).toInt()) * 1000) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            SwitchRow("Smart fade", "No fading while a full album plays in order — keeps gapless albums seamless", Icons.Rounded.Album, smartFade, Settings::setSmartCrossfade)
            Divider()
            SettingRow("Jump buttons", "Skip back / forward in the player", Icons.Rounded.Forward10)
            ChipRow(listOf(0 to "Off", 5 to "5 s", 10 to "10 s", 15 to "15 s", 30 to "30 s"), skipS, Settings::setSkipSeconds)
            Divider()
            SwitchRow("Volume levelling", "Keeps every song at a similar loudness", Icons.Rounded.VolumeUp, leveling, Settings::setLeveling)
            Divider()
            SettingRow("Equalizer", if (eqOn) "On · saved per headphone" else "Off", Icons.Rounded.Equalizer, onClick = onEqualizer)
        }

        Section("Look") {
            SwitchRow("Full-screen player", "Off = floating card over the wavy background", Icons.Rounded.OpenInFull, expanded, Settings::setExpandedCard)
            Divider()
            SwitchRow("Moving artwork", "Artwork slowly drifts while playing", Icons.Rounded.AutoAwesome, animatedArt, Settings::setAnimatedArt)
            Divider()
            SwitchRow("Show translations", "Second lyric line from translated .lrc files", Icons.Rounded.Translate, translation, Settings::setShowTranslation)
        }

        Section("Lyrics") {
            SettingRow("Font", null, Icons.Rounded.TextFields)
            ChipRow(Settings.LyricFont.entries.map { it to it.label }, lyricFont, Settings::setLyricFont)
            Divider()
            SettingRow("Size", null, Icons.Rounded.FormatSize)
            ChipRow(listOf(0.85f to "Small", 1f to "Normal", 1.15f to "Large", 1.3f to "Huge"), lyricSize, Settings::setLyricSize)
            Divider()
            SettingRow("Color", null, Icons.Rounded.ColorLens)
            ChipRow(Settings.LyricColor.entries.map { it to it.label }, lyricColor, Settings::setLyricColor)
            Divider()
            SwitchRow("Translate lyrics automatically", "On-device Google translator · language pack downloads once, then works offline", Icons.Rounded.Translate, autoTr) {
                Settings.setAutoTranslate(it); onTranslationChanged()
            }
            if (autoTr) {
                ChipRow(com.aurora.player.lyrics.LyricTranslator.targets, trTo, { Settings.setTranslateTo(it); onTranslationChanged() })
            }
            Divider()
            SettingRow("Share lyric cards", "In the lyrics, long-press a line, tap more lines, then Share", Icons.Rounded.IosShare)
        }

        Section("Library") {
            SettingRow("Hide short audio", "Skip clips shorter than this", Icons.Rounded.GraphicEq)
            ChipRow(
                listOf(0 to "Show all", 30 to "30 sec", 60 to "1 min", 120 to "2 min"),
                minDur, { Settings.setMinDuration(it); onRescan() },
            )
            Divider()
            SwitchRow("Hide voice notes & recordings", "WhatsApp, Telegram, call & voice recorder folders", Icons.Rounded.MicOff, hideVoice) {
                Settings.setHideVoiceNotes(it); onRescan()
            }
            Divider()
            SettingRow(
                "Find missing covers",
                coverProgress ?: "Downloads album art from the iTunes catalogue (sends artist + album name)",
                Icons.Rounded.Image,
                onClick = onFetchCovers,
            )
            Divider()
            SettingRow("Clean up duplicates", "Keep the copy with lyrics / best quality, delete the rest", Icons.Rounded.CopyAll, onClick = onDuplicates)
            Divider()
            SettingRow("Rescan library", null, Icons.Rounded.Refresh, onClick = onRescan)
        }

        Section("You") {
            SettingRow("Your listening", "Minutes, top songs, top artists", Icons.Rounded.BarChart, onClick = onStats)
        }

        Section("Backup") {
            SettingRow("Export backup", "Play counts, playlists, history and song edits", Icons.Rounded.FileUpload, onClick = {
                exporter.launch("aurora-backup-${LocalDate.now()}.json")
            })
            Divider()
            SettingRow("Restore backup", "Merges with what's on this phone", Icons.Rounded.FileDownload, onClick = {
                importer.launch(arrayOf("application/json", "text/*", "*/*"))
            })
        }

        Section("Works with") {
            SettingRow("Home-screen widget", "Style, transparency, cover & lyrics. Add it: long-press home screen → Widgets → Aurora", Icons.Rounded.Widgets, onClick = onWidget)
            Divider()
            SettingRow("Android Auto & watches", "Browse and control from your car or Wear OS watch", Icons.Rounded.DirectionsCar)
        }
        Row(Modifier.padding(top = 24.dp)) {
            Column {
                Text("Aurora 1.2", color = Color.White.copy(alpha = 0.4f))
            }
        }
    }
}
