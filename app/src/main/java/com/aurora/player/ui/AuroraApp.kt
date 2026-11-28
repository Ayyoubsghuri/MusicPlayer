package com.aurora.player.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.animation.togetherWith
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aurora.player.MainViewModel
import com.aurora.player.ui.library.LibraryScreen
import com.aurora.player.ui.library.MiniPlayer
import com.aurora.player.ui.player.NowPlayingActions
import com.aurora.player.ui.player.NowPlayingScreen
import com.aurora.player.ui.player.Pill
import com.aurora.player.ui.player.PlayerMode
import com.aurora.player.ui.theme.Palette
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val audioPermission =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

@Composable
fun AuroraApp(vm: MainViewModel) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED)
    }
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        granted = res[audioPermission] == true ||
            ContextCompat.checkSelfPermission(context, audioPermission) == PackageManager.PERMISSION_GRANTED
        asked = true
    }
    val permissions = remember {
        when {
            Build.VERSION.SDK_INT >= 33 -> arrayOf(audioPermission, Manifest.permission.POST_NOTIFICATIONS)
            Build.VERSION.SDK_INT <= 28 -> arrayOf(audioPermission, Manifest.permission.WRITE_EXTERNAL_STORAGE)
            else -> arrayOf(audioPermission)
        }
    }
    LaunchedEffect(Unit) { if (!granted && !asked) launcher.launch(permissions) }
    LaunchedEffect(granted) { if (granted) vm.refreshLibrary() }

    val songs by vm.songs.collectAsStateWithLifecycle()
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val current by vm.currentSong.collectAsStateWithLifecycle()
    val state by vm.player.state.collectAsStateWithLifecycle()
    val lyrics by vm.lyrics.collectAsStateWithLifecycle()
    val expandedCard by vm.expandedCard.collectAsStateWithLifecycle()
    val coverProgress by vm.coverProgress.collectAsStateWithLifecycle()
    val toast by vm.toast.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf(Page.None) }
    var optionsOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val translating by vm.translating.collectAsStateWithLifecycle()
    var shareLines by remember { mutableStateOf<List<com.aurora.player.lyrics.LyricLine>?>(null) }
    // Android's own "allow Aurora to move this to trash?" dialog
    val deleteReq by vm.deleteRequest.collectAsStateWithLifecycle()
    val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        vm.onDeleteDialogResult(res.resultCode == android.app.Activity.RESULT_OK)
    }
    LaunchedEffect(deleteReq) {
        deleteReq?.let { deleteLauncher.launch(androidx.activity.result.IntentSenderRequest.Builder(it.sender).build()) }
    }
    // After a successful delete, leave the duplicates screen so the result is visible in the library.
    val deletedCount by vm.deleted.collectAsStateWithLifecycle()
    LaunchedEffect(deletedCount) {
        if (deletedCount > 0 && page == Page.Duplicates) page = Page.None
    }
    LaunchedEffect(toast) {
        toast?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show(); vm.toastShown() }
    }
    val colors = animatedArtColors(current)
    val queue = remember(state.queue, songs) {
        val byId = songs.associateBy { it.id }
        state.queue.mapNotNull { byId[it] }
    }

    val scope = rememberCoroutineScope()
    val expansion = remember { Animatable(0f) }
    var mode by rememberSaveable { mutableStateOf(PlayerMode.Art) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var miniArt by remember { mutableStateOf(Rect.Zero) }
    var fullArt by remember { mutableStateOf(Rect.Zero) }
    val sheetSpring = spring<Float>(dampingRatio = 0.86f, stiffness = 280f)

    fun open() = scope.launch { expansion.animateTo(1f, sheetSpring) }
    fun close() = scope.launch { expansion.animateTo(0f, sheetSpring) }

    val openRequest by vm.openPlayer.collectAsStateWithLifecycle()
    LaunchedEffect(openRequest, current != null) {
        if (openRequest > 0 && current != null) expansion.animateTo(1f, sheetSpring)
    }

    // Nothing playing any more -> fold the player away.
    LaunchedEffect(current == null) { if (current == null) expansion.snapTo(0f) }

    BackHandler(enabled = expansion.value > 0.5f) {
        if (mode != PlayerMode.Art && !landscape) mode = PlayerMode.Art else close()
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val heightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        // Springs can overshoot slightly past 0/1; clamp so shapes/alphas never get negative values.
        val e = expansion.value.coerceIn(0f, 1f)
        val density = LocalDensity.current

        fun dragBy(dy: Float) = scope.launch { expansion.snapTo((expansion.value - dy / heightPx).coerceIn(0f, 1f)) }
        fun settle(velocityY: Float) = scope.launch {
            val open = if (velocityY < -900f) true else if (velocityY > 900f) false else expansion.value > 0.5f
            expansion.animateTo(if (open) 1f else 0f, sheetSpring, initialVelocity = -velocityY / heightPx)
        }

        // Library — recedes like a card when the player rises over it.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = 1f - 0.07f * e
                    scaleX = s; scaleY = s
                    translationY = 14.dp.toPx() * e
                    shape = RoundedCornerShape(lerp(0.dp, 34.dp, (e * 3).coerceAtMost(1f)))
                    clip = e > 0f
                }
        ) {
            if (!granted) {
                PermissionScreen(asked) {
                    if (asked) context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    ) else launcher.launch(permissions)
                }
            } else {
                LibraryScreen(
                    songs = songs,
                    currentId = current?.id,
                    loaded = loaded,
                    onPlay = { list, i -> vm.play(list, i) },
                    onShuffle = { vm.shuffle(it) },
                    onRescan = { vm.refreshLibrary() },
                    hasMini = current != null,
                    onSettings = { page = Page.Settings },
                    onOpenDuplicates = { page = Page.Duplicates },
                    onDeleteSong = { vm.delete(listOf(it)) },
                    miniPlayer = {
                        current?.let { song ->
                            MiniPlayer(
                                song = song,
                                colors = colors,
                                isPlaying = state.isPlaying,
                                durationMs = state.durationMs,
                                position = { vm.player.positionMs },
                                onToggle = vm.player::togglePlay,
                                onNext = { vm.player.next() },
                                onPrev = { vm.player.previous() },
                                onOpen = { open() },
                                onVerticalDrag = { dragBy(it) },
                                onVerticalDragEnd = { settle(it) },
                                hideArt = e > 0.001f && fullArt != Rect.Zero,
                                onArtBounds = { miniArt = it },
                                modifier = Modifier.graphicsLayer { alpha = (1f - e * 2.5f).coerceIn(0f, 1f) },
                            )
                        }
                    },
                )
            }
        }

        if (e > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f * e)))

        // Player sheet
        if (e > 0.001f && current != null) {
            val sheetDrag = Modifier.draggable(
                state = rememberDraggableState { dragBy(it) },
                orientation = Orientation.Vertical,
                onDragStopped = { settle(it) },
            )
            val wholeScreenDrag = !landscape && mode == PlayerMode.Art
            NowPlayingScreen(
                song = current,
                colors = colors,
                state = state,
                queue = queue,
                position = { vm.player.positionMs },
                lyrics = lyrics,
                mode = mode,
                landscape = landscape,
                hideArt = e < 0.999f && miniArt != Rect.Zero,
                onArtBounds = { r ->
                    // store where the artwork sits when the sheet is fully open
                    fullArt = r.translate(0f, -(1f - expansion.value.coerceIn(0f, 1f)) * heightPx)
                },
                dragHandle = if (wholeScreenDrag) Modifier else sheetDrag,
                expanded = expandedCard,
                onToggleExpanded = { vm.setExpandedCard(!expandedCard) },
                actions = NowPlayingActions(
                    onCollapse = { close() },
                    onToggle = vm.player::togglePlay,
                    onNext = { vm.player.next() },
                    onPrev = { vm.player.previous() },
                    onSeek = { vm.player.seekTo(it) },
                    onShuffle = { vm.player.toggleShuffle() },
                    onRepeat = { vm.player.cycleRepeat() },
                    onJump = { vm.player.jumpTo(it) },
                    onRetryLyrics = vm::retryLyrics,
                    onImportLyrics = vm::importLyrics,
                    onMode = { mode = it },
                    onShareLines = { lines -> shareLines = lines },
                    onSkip = { vm.player.skipBy(it) },
                    translating = translating,
                    onOptions = { optionsOpen = true },
                ),
                modifier = Modifier
                    .graphicsLayer {
                        translationY = (1f - e) * heightPx
                        shape = RoundedCornerShape(lerp(40.dp, 0.dp, ((e - 0.85f) / 0.15f).coerceIn(0f, 1f)))
                        clip = true
                    }
                    .then(if (wholeScreenDrag) sheetDrag else Modifier),
            )
        }

        // Shared artwork flying between the mini player and the full player.
        if (e > 0.001f && e < 0.999f && current != null && miniArt != Rect.Zero && fullArt != Rect.Zero) {
            val r = lerp(miniArt, fullArt, e)
            with(density) {
                Artwork(
                    current,
                    Modifier
                        .offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                        .size(r.width.toDp(), r.height.toDp())
                        .graphicsLayer { shadowElevation = 24f * e },
                    RoundedCornerShape(lerp(14.dp, 14.dp, e)),
                    crossfade = false,
                )
            }
        }

        // Song options (sleep timer, speed, tools)
        androidx.compose.animation.AnimatedVisibility(
            visible = optionsOpen && current != null,
            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it / 2 },
            exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutVertically { it / 2 },
        ) {
            current?.let { song ->
                com.aurora.player.ui.screens.PlayerOptionsSheet(
                    song = song,
                    onDismiss = { optionsOpen = false },
                    onEditInfo = { optionsOpen = false; editing = true },
                    onFindCover = { optionsOpen = false; vm.findCover(song) },
                    onEqualizer = { optionsOpen = false; page = Page.Equalizer },
                    onFavorite = { optionsOpen = false; vm.addToPlaylist("Favorites", song) },
                    onDelete = { optionsOpen = false; vm.delete(listOf(song)) },
                    positionMs = { vm.player.positionMs },
                    allSongs = songs,
                )
            }
        }
        if (editing) current?.let { song ->
            com.aurora.player.ui.screens.EditInfoDialog(
                song = song,
                original = com.aurora.player.data.Overrides.edit(song.id),
                onSave = { vm.editInfo(song, it); editing = false },
                onDismiss = { editing = false },
            )
        }

        // Lyric card studio
        androidx.compose.animation.AnimatedVisibility(
            visible = shareLines != null && current != null,
            enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut(),
        ) {
            val lines = shareLines
            val song = current
            if (lines != null && song != null) {
                com.aurora.player.ui.share.ShareStudio(song, lines, colors, onClose = { shareLines = null })
            }
        }

        // Full pages
        androidx.compose.animation.AnimatedContent(
            targetState = page,
            transitionSpec = {
                if (targetState == Page.None) androidx.compose.animation.EnterTransition.None togetherWith
                    (androidx.compose.animation.slideOutHorizontally { it } + androidx.compose.animation.fadeOut())
                else (androidx.compose.animation.slideInHorizontally { it } + androidx.compose.animation.fadeIn()) togetherWith
                    androidx.compose.animation.fadeOut()
            },
            label = "pages",
        ) { p ->
            when (p) {
                Page.None -> Box(Modifier)
                Page.Settings -> com.aurora.player.ui.screens.SettingsScreen(
                    coverProgress = coverProgress,
                    onBack = { page = Page.None },
                    onEqualizer = { page = Page.Equalizer },
                    onStats = { page = Page.Stats },
                    onRescan = { vm.refreshLibrary() },
                    onFetchCovers = { vm.fetchMissingCovers() },
                    onExport = vm::exportBackup,
                    onImport = vm::importBackup,
                    onDuplicates = { page = Page.Duplicates },
                    onWidget = { page = Page.Widget },
                    onTranslationChanged = { vm.retranslate() },
                )
                Page.Widget -> com.aurora.player.widget.WidgetSettingsPage(onBack = { page = Page.Settings })
                Page.Duplicates -> com.aurora.player.ui.screens.DuplicatesScreen(
                    load = { vm.duplicateReport() },
                    onBack = { page = Page.None },
                    onDelete = { vm.delete(it) },
                    onPlay = { vm.play(listOf(it), 0) },
                )
                Page.Equalizer -> com.aurora.player.ui.screens.EqualizerScreen(onBack = { page = Page.Settings })
                Page.Stats -> com.aurora.player.ui.screens.StatsScreen(
                    songs = songs, stats = vm.stats.collectAsStateWithLifecycle().value,
                    onBack = { page = Page.Settings },
                    onPlay = { list, i -> vm.play(list, i); page = Page.None },
                )
            }
        }
    }
}

enum class Page { None, Settings, Equalizer, Stats, Duplicates, Widget }

@Composable
private fun PermissionScreen(denied: Boolean, onRequest: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Palette.Background), contentAlignment = Alignment.BottomStart) {
        AnimatedPermissionGlow()
        Column(Modifier.padding(28.dp).padding(bottom = 48.dp)) {
            Text("Your music,\nbeautifully\nin sync.", style = MaterialTheme.typography.displayLarge.copy(fontSize = MaterialTheme.typography.displayLarge.fontSize * 1.3f, lineHeight = MaterialTheme.typography.displayLarge.lineHeight * 1.3f), color = Color.White)
            Spacer(Modifier.height(14.dp))
            Text(
                if (denied) "Access to audio files was denied. Allow it in settings so Aurora can find your songs."
                else "Aurora plays the music stored on your phone. Allow access to your audio files to begin.",
                style = MaterialTheme.typography.bodyLarge, color = Color.White.copy(alpha = 0.65f),
            )
            Spacer(Modifier.height(24.dp))
            Pill(if (denied) "Open settings" else "Allow access", onRequest)
        }
    }
}

@Composable
private fun AnimatedPermissionGlow() {
    val fallback = remember { ArtColors.fromHsl(14f, 0.85f) }
    AnimatedBackdropCompat(fallback)
}

@Composable
private fun AnimatedBackdropCompat(colors: ArtColors) {
    com.aurora.player.ui.player.AnimatedBackdrop(null, colors, Modifier.fillMaxSize())
}
