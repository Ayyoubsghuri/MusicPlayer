package com.aurora.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.aurora.player.data.Song
import com.aurora.player.lyrics.LrcParser
import com.aurora.player.lyrics.LyricsResult
import com.aurora.player.playback.PlayerUiState
import com.aurora.player.ui.ArtColors
import com.aurora.player.ui.library.LibraryScreen
import com.aurora.player.ui.library.MiniPlayer
import com.aurora.player.ui.player.NowPlayingActions
import com.aurora.player.ui.player.NowPlayingScreen
import com.aurora.player.ui.player.PlayerMode
import com.aurora.player.ui.theme.AuroraTheme
import com.aurora.player.ui.theme.Palette
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h880dp-xxhdpi")
class ScreenshotTest {

    @get:Rule val rule = createComposeRule()

    private fun song(i: Int, title: String, artist: String, album: String, year: Int) = Song(
        id = i.toLong(), title = title, artist = artist, album = album, albumId = 1000L + i,
        durationMs = 200_000L + i * 7_000, year = year, track = i, mimeType = if (i % 2 == 0) "audio/flac" else "audio/mpeg",
        path = null, dateAdded = i.toLong(),
    )

    private val songs = listOf(
        song(1, "Amber Hours", "Nadia Vell", "Low Sun", 2019),
        song(2, "Glass Harbour", "The Quiet Fleet", "Harbour", 2021),
        song(3, "Origin", "Ilan Moreau", "Origin", 2019),
        song(4, "The Loop", "Ilan Moreau", "The Loop", 2024),
        song(5, "Paper Planets", "Juno Ash", "Orbit", 2016),
        song(6, "Neon Psalm", "Kite Theory", "Psalms", 2018),
        song(7, "Saltwater", "Mara Lune", "Tides", 2022),
        song(8, "Velvet Static", "Ozo", "Static", 1998),
        song(9, "Northbound", "Ferris & Co", "Maps", 2011),
    )

    private val lrc = """
        [00:01.00]
        [00:06.00]City lights are humming low tonight
        [00:10.20]I keep the window open for the sound
        [00:14.50]Every echo carries you back home
        [00:18.80]Hold the moment, never let it fall
        [00:23.00]We were dancing in the afterglow
        [00:27.40]Painting colours on the midnight wall
        [00:31.00]
        [00:42.00]Say my name like it's the only song
    """.trimIndent()

    private val actions = NowPlayingActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})

    private fun shoot(name: String, content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { AuroraTheme { Box(Modifier.fillMaxSize().background(Palette.Background)) { content() } } }
        rule.mainClock.advanceTimeBy(2_500)
        rule.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    @Test fun parser() {
        val l = LrcParser.parse(lrc, 200_000)!!
        assertTrue(l.synced)
        assertTrue(l.lines.first().isInterlude) // 6s intro
        assertTrue(l.lines.any { it.isInterlude && it.startMs > 30_000 }) // break before last line
        assertEquals("City lights are humming low tonight", l.lines[1].text)
        assertEquals(6, l.lines[1].words.size)
        val enhanced = LrcParser.parse("[00:01.00]<00:01.00>Hold <00:01.50>on <00:02.40>tight<00:03.10>", 10_000)!!
        val w = enhanced.lines.first { !it.isInterlude }.words
        assertEquals(listOf("Hold ", "on ", "tight"), w.map { it.text })
        assertEquals(2_400L, w[2].startMs)
        assertEquals(3_100L, w[2].endMs)
    }

    @Test fun library() = shoot("library") {
        LibraryScreen(
            songs = songs, currentId = 4, loaded = true,
            onPlay = { _, _ -> }, onShuffle = {}, onRescan = {}, hasMini = true,
            miniPlayer = {
                MiniPlayer(
                    song = songs[3], colors = ArtColors.fromHsl(14f, 0.85f), isPlaying = true,
                    durationMs = 200_000, position = { 64_000 }, onToggle = {}, onNext = {}, onPrev = {},
                    onOpen = {}, onVerticalDrag = {}, onVerticalDragEnd = {}, hideArt = false, onArtBounds = {},
                )
            },
        )
    }

    private fun player(name: String, mode: PlayerMode, time: Long, landscape: Boolean = false) = shoot(name) {
        NowPlayingScreen(
            song = songs[3], colors = ArtColors.fromHsl(48f, 0.6f),
            state = PlayerUiState(currentId = 4, isPlaying = true, durationMs = 228_000, queue = songs.map { it.id }, queueIndex = 3),
            queue = songs, position = { time },
            lyrics = LyricsResult.Found(LrcParser.parse(lrc, 228_000)!!, "test"),
            mode = mode, landscape = landscape, actions = actions,
            hideArt = false, onArtBounds = { _: Rect -> }, dragHandle = Modifier,
        )
    }

    @Test fun playerArt() = player("player_art", PlayerMode.Art, 64_000)
    @Test fun playerLyrics() = player("player_lyrics", PlayerMode.Lyrics, 12_300)
    @Test fun playerQueue() = player("player_queue", PlayerMode.Queue, 12_300)
    @Test fun playerInterlude() = player("player_interlude", PlayerMode.Lyrics, 36_000)

    @Config(qualifiers = "w880dp-h400dp-land-xxhdpi")
    @Test fun landscapeLyrics() = player("landscape_lyrics", PlayerMode.Lyrics, 16_000, landscape = true)
}
