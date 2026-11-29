package com.aurora.player.playback

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.aurora.player.MainActivity
import com.aurora.player.data.MusicRepository
import com.aurora.player.data.Settings
import com.aurora.player.data.RepeatState
import com.aurora.player.data.SleepTimer
import com.aurora.player.data.Song
import com.aurora.player.data.Stats
import com.aurora.player.widget.PlayerWidget
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class PlaybackService : MediaLibraryService() {

    private var session: MediaLibrarySession? = null
    private lateinit var player: ExoPlayer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())

    // library cache for Android Auto / playback resumption
    private var library: List<Song> = emptyList()
    private val libraryLock = Mutex()
    private var lastBrowsed: List<Song> = emptyList()

    // listening-stats bookkeeping for the current item
    private var currentId: Long? = null
    private var listenedMs = 0L
    private var counted = false
    private var pendingStatsMs = 0L
    private var lastTick = 0L
    private var tickCount = 0

    // lyrics for the widget's live line
    private val lyricsRepo by lazy { com.aurora.player.lyrics.LyricsRepository(this) }
    private var widgetLyrics: com.aurora.player.lyrics.Lyrics? = null
    private var lyricsJob: kotlinx.coroutines.Job? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        Settings.init(this)
        Stats.init(this)

        player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(openApp)
            .build()

        player.addListener(listener)
        AudioFx.attach(player.audioSessionId)
        AudioFx.detectDevice(this)
        (getSystemService(AUDIO_SERVICE) as AudioManager).registerAudioDeviceCallback(deviceCallback, handler)

        scope.launch { combine(Settings.speed, Settings.pitch) { s, p -> PlaybackParameters(s, p) }.collect { player.playbackParameters = it } }
        scope.launch { Settings.eqEnabled.collect { AudioFx.applyEnabled() } }
        scope.launch { Settings.leveling.collect { AudioFx.applyEnabled() } }
        scope.launch {
            SleepTimer.state.collect { st ->
                if (!st.waitingForSongEnd && player.pauseAtEndOfMediaItems && st.endsAt == 0L) player.pauseAtEndOfMediaItems = false
                if (st.waitingForSongEnd) player.pauseAtEndOfMediaItems = true
            }
        }
        scope.launch {
            combine(Settings.widgetStyle, Settings.widgetOpacity, Settings.widgetLyrics, Settings.widgetCover) { _, _, _, _ -> }
                .collect { PlayerWidget.refresh(this@PlaybackService) }
        }
        scope.launch {
            RepeatState.state.collect { rs ->
                val counting = rs.timesLeft > 0 && rs.songId != null && rs.songId == currentId
                if (counting && savedRepeatMode == null) {
                    savedRepeatMode = player.repeatMode
                    player.repeatMode = Player.REPEAT_MODE_ONE
                } else if (!counting && savedRepeatMode != null) {
                    player.repeatMode = savedRepeatMode!!
                    savedRepeatMode = null
                }
            }
        }
        scope.launch { Settings.links.collect { if (player.shuffleModeEnabled) rebuildShuffle(force = true); ensureLinkedNext() } }
        handler.post(ticker)
    }

    // ---------------------------------------------------------------- shuffle, links, smart fade

    private var savedRepeatMode: Int? = null
    private var albumInOrder = false
    private var shuffleSignature = ""
    private val random = java.security.SecureRandom()

    /** Fade length to use now: none while a whole album plays in order (keeps gapless albums gapless). */
    private fun effectiveFade(): Int =
        if (Settings.smartCrossfade.value && albumInOrder && !player.shuffleModeEnabled) 0 else Settings.crossfadeMs.value

    private fun computeAlbumInOrder(): Boolean {
        val n = player.mediaItemCount
        if (n < 3) return false
        val first = player.getMediaItemAt(0).mediaMetadata.albumTitle?.toString() ?: return false
        return (1 until n).all { player.getMediaItemAt(it).mediaMetadata.albumTitle?.toString() == first }
    }

    /**
     * True random order (every song once, no favouring), except linked songs stay together:
     * if A is linked to B, B always plays straight after A.
     */
    private fun rebuildShuffle(force: Boolean) {
        val n = player.mediaItemCount
        if (n < 2) return
        val ids = (0 until n).map { player.getMediaItemAt(it).mediaId.toLongOrNull() ?: -1L }
        val signature = ids.joinToString(",") + "|" + Settings.links.value.hashCode()
        if (!force && signature == shuffleSignature) return
        shuffleSignature = signature

        val links = Settings.links.value
        val byId = HashMap<Long, MutableList<Int>>()
        ids.forEachIndexed { i, id -> byId.getOrPut(id) { mutableListOf() } += i }
        val next = IntArray(n) { -1 }
        val targeted = BooleanArray(n)
        for (i in 0 until n) {
            val to = links[ids[i]] ?: continue
            val j = byId[to]?.firstOrNull { it != i && !targeted[it] } ?: continue
            next[i] = j; targeted[j] = true
        }
        val used = BooleanArray(n)
        val units = ArrayList<IntArray>()
        fun chain(start: Int) {
            val c = ArrayList<Int>()
            var cur = start
            while (cur >= 0 && !used[cur]) { used[cur] = true; c += cur; cur = next[cur] }
            if (c.isNotEmpty()) units += c.toIntArray()
        }
        for (i in 0 until n) if (!targeted[i]) chain(i)
        for (i in 0 until n) if (!used[i]) chain(i) // cycles
        // Fisher–Yates
        for (k in units.size - 1 downTo 1) {
            val r = random.nextInt(k + 1)
            val t = units[k]; units[k] = units[r]; units[r] = t
        }
        // keep the playing song's unit first so playback continues naturally
        val cur = player.currentMediaItemIndex
        val ci = units.indexOfFirst { cur in it }
        if (ci > 0) units.add(0, units.removeAt(ci))
        val order = units.flatMap { it.toList() }.toIntArray()
        player.setShuffleOrder(androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder(order, random.nextLong()))
    }

    /** If the current song is linked to another, make sure that one comes next. */
    private fun ensureLinkedNext() {
        val id = currentId ?: return
        val target = Settings.links.value[id] ?: return
        val nextIdx = player.nextMediaItemIndex
        if (nextIdx != C.INDEX_UNSET && player.getMediaItemAt(nextIdx).mediaId == target.toString()) return
        val cur = player.currentMediaItemIndex
        val existing = (0 until player.mediaItemCount).firstOrNull { it != cur && player.getMediaItemAt(it).mediaId == target.toString() }
        if (player.shuffleModeEnabled && existing != null) { rebuildShuffle(force = true); return }
        if (existing != null && !player.shuffleModeEnabled) {
            player.moveMediaItem(existing, if (existing > cur) cur + 1 else cur)
            return
        }
        scope.launch {
            val song = songs().firstOrNull { it.id == target } ?: return@launch
            player.addMediaItem(player.currentMediaItemIndex + 1, song.toMediaItem())
            if (player.shuffleModeEnabled) rebuildShuffle(force = true)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    // ---------------------------------------------------------------- periodic work

    private val ticker = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, 100)
        }
    }

    private fun tick() {
        val now = System.currentTimeMillis()
        val dt = if (lastTick == 0L) 0L else (now - lastTick).coerceIn(0, 1000)
        lastTick = now
        tickCount++

        // fade out the end / fade in the start of each song
        val fade = effectiveFade()
        if (fade > 0 && player.isPlaying) {
            val dur = player.duration
            val pos = player.currentPosition
            val out = if (dur > 0 && dur - pos < fade) ((dur - pos).toFloat() / fade) else 1f
            val inn = if (pos < fade / 2) pos.toFloat() / (fade / 2f) else 1f
            player.volume = minOf(out, inn).coerceIn(0f, 1f)
        } else if (player.volume != 1f && fade == 0) player.volume = 1f

        // A–B section loop
        RepeatState.state.value.let { rs ->
            val a = rs.loopA; val b = rs.loopB
            if (a != null && b != null && player.isPlaying && player.currentPosition >= b) player.seekTo(a)
        }

        // listening time & play counts
        val id = currentId
        if (id != null && player.isPlaying) {
            listenedMs += dt
            pendingStatsMs += dt
            val dur = player.duration
            if (!counted && (listenedMs >= 30_000 || (dur > 0 && listenedMs >= dur / 2))) {
                counted = true
                Stats.countPlay(id)
            }
        }

        if (tickCount % 10 == 0) { // every second
            if (id != null && pendingStatsMs > 0) { Stats.addListening(id, pendingStatsMs); pendingStatsMs = 0 }
            checkSleepTimer()
            if (player.isPlaying) updateWidget()
        }
        if (tickCount % 50 == 0) { // every 5 seconds
            saveState()
        }
        if (tickCount % 300 == 0) Stats.flush()
    }

    private fun checkSleepTimer() {
        val st = SleepTimer.state.value
        if (st.endsAt > 0 && System.currentTimeMillis() >= st.endsAt) {
            if (st.finishSong && player.isPlaying) {
                SleepTimer.endOfSong()
                player.pauseAtEndOfMediaItems = true
            } else {
                player.pause()
                SleepTimer.cancel()
            }
        }
    }

    private fun saveState() {
        if (player.mediaItemCount == 0) return
        val ids = (0 until player.mediaItemCount).mapNotNull { player.getMediaItemAt(it).mediaId.toLongOrNull() }
        Settings.saveQueue(ids, player.currentMediaItemIndex, player.currentPosition)
        val id = currentId ?: return
        if (player.duration >= MusicRepository.LONG_TRACK_MS) {
            val pos = player.currentPosition
            Settings.setResumePosition(id, if (pos > 30_000 && player.duration - pos > 30_000) pos else 0L)
        }
    }

    // ---------------------------------------------------------------- player events

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val prev = currentId
            if (prev != null) {
                if (pendingStatsMs > 0) { Stats.addListening(prev, pendingStatsMs); pendingStatsMs = 0 }
                if (!counted && listenedMs < 30_000 && reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) Stats.countSkip(prev)
            }
            currentId = mediaItem?.mediaId?.toLongOrNull()
            listenedMs = 0; counted = false
            loadWidgetLyrics()
            if (effectiveFade() > 0) player.volume = 0f
            // counted repeats / A-B loop belong to one song
            val rs = RepeatState.state.value
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT && rs.timesLeft > 0 && rs.songId == currentId) {
                RepeatState.consumeRepeat()
            } else if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT && (rs.songId != null || rs.loopA != null)) {
                RepeatState.reset()
            }
            ensureLinkedNext()

            // jump back to where a long track was left
            val id = currentId
            if (id != null && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                val resume = Settings.resumePosition(id)
                if (resume > 0) player.seekTo(resume)
            }
            updateWidget()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                // sleep timer "finish the song" reached its end
                player.pauseAtEndOfMediaItems = false
                SleepTimer.cancel()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) { saveState(); Stats.flush() }
            updateWidget()
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (shuffleModeEnabled) rebuildShuffle(force = true)
            updateWidget()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                albumInOrder = computeAlbumInOrder()
                if (player.shuffleModeEnabled) rebuildShuffle(force = false)
            }
        }
        override fun onRepeatModeChanged(repeatMode: Int) = updateWidget()
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) = updateWidget()

        override fun onAudioSessionIdChanged(audioSessionId: Int) = AudioFx.attach(audioSessionId)
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = AudioFx.detectDevice(this@PlaybackService)
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = AudioFx.detectDevice(this@PlaybackService)
    }

    private fun loadWidgetLyrics() {
        widgetLyrics = null
        lyricsJob?.cancel()
        val id = currentId ?: return
        lyricsJob = scope.launch {
            val song = songs().firstOrNull { it.id == id } ?: return@launch
            val res = runCatching { lyricsRepo.load(song) }.getOrNull()
            widgetLyrics = (res as? com.aurora.player.lyrics.LyricsResult.Found)?.lyrics?.takeIf { it.synced }
            updateWidget()
        }
    }

    private fun updateWidget() {
        if (!PlayerWidget.hasWidgets(this)) return
        val md = player.currentMediaItem?.mediaMetadata
        val id = currentId
        val pos = player.currentPosition
        var line: String? = null
        var next: String? = null
        handler.removeCallbacks(lineTick)
        widgetLyrics?.let { lyr ->
            // look slightly ahead: the launcher needs a moment to redraw the widget
            val t = pos - (id?.let { Settings.lyricOffset(it) } ?: 0L) + WIDGET_LEAD_MS
            val idx = lyr.activeIndex(t)
            fun text(i: Int) = lyr.lines.getOrNull(i)?.let { if (it.isInterlude) "\u2022 \u2022 \u2022" else it.text }
            line = if (idx < 0) "\u2022 \u2022 \u2022" else text(idx)
            next = lyr.lines.drop(idx + 1).firstOrNull { !it.isInterlude }?.text
            // wake up exactly when the next line starts instead of waiting for the 1-second tick
            val upcoming = lyr.lines.getOrNull(idx + 1)
            if (upcoming != null && player.isPlaying) {
                val speed = player.playbackParameters.speed.coerceAtLeast(0.1f)
                val wait = ((upcoming.startMs - t) / speed).toLong().coerceIn(15L, 10_000L)
                handler.postDelayed(lineTick, wait)
            }
        }
        com.aurora.player.widget.PlayerWidget.push(
            this,
            com.aurora.player.widget.WidgetState(
                title = md?.title?.toString(),
                artist = md?.artist?.toString(),
                songId = id,
                artUri = md?.artworkUri,
                isPlaying = player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING),
                shuffle = player.shuffleModeEnabled,
                repeatMode = player.repeatMode,
                liked = id != null && Stats.state.value.playlists["Favorites"].orEmpty().contains(id),
                line = line,
                nextLine = next,
                positionMs = pos.coerceAtLeast(0),
                durationMs = player.duration.coerceAtLeast(0),
            ),
        )
    }

    private val lineTick = Runnable { updateWidget() }

    /** Every button on the home-screen widget. */
    fun onWidgetAction(action: String) {
        scope.launch {
            if (player.mediaItemCount == 0) restoreQueue()
            when (action) {
                PlayerWidget.ACTION_PLAY -> if (player.isPlaying) player.pause() else {
                    if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                    if (player.playbackState == Player.STATE_IDLE) player.prepare()
                    player.play()
                }
                PlayerWidget.ACTION_NEXT -> player.seekToNext()
                PlayerWidget.ACTION_PREV -> player.seekToPrevious()
                PlayerWidget.ACTION_SHUFFLE -> player.shuffleModeEnabled = !player.shuffleModeEnabled
                PlayerWidget.ACTION_REPEAT -> player.repeatMode = when (player.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
                PlayerWidget.ACTION_LIKE -> currentId?.let { Stats.toggleFavorite(it) }
            }
            updateWidget()
        }
    }

    /** Bring back the last queue (used when the widget/headset wakes Aurora up). */
    private suspend fun restoreQueue() {
        val (ids, index, pos) = Settings.savedQueue() ?: return
        val byId = songs().associateBy { it.id }
        val items = ids.mapNotNull { byId[it]?.toMediaItem() }
        if (items.isEmpty()) return
        player.setMediaItems(items, index.coerceIn(0, items.size - 1), pos)
        player.prepare()
    }

    // ---------------------------------------------------------------- library (Android Auto, resumption)

    private suspend fun songs(): List<Song> = libraryLock.withLock {
        if (library.isEmpty()) library = runCatching { MusicRepository.loadSongs(this) }.getOrDefault(emptyList())
        library
    }

    private fun folder(id: String, title: String, subtitle: String? = null) = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setSubtitle(subtitle)
                .setIsBrowsable(true).setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build()
        ).build()

    private suspend fun children(parentId: String): List<MediaItem> {
        val all = songs()
        return when {
            parentId == ROOT -> listOf(
                folder("songs", "Songs", "${all.size} songs"),
                folder("albums", "Albums"),
                folder("artists", "Artists"),
                folder("smart", "For you", "Most played, recently added…"),
            )
            parentId == "songs" -> all.also { lastBrowsed = it }.map { it.toMediaItem() }
            parentId == "albums" -> MusicRepository.albums(all).map { folder(it.key, it.title, it.subtitle) }
            parentId == "artists" -> MusicRepository.artists(all).map { folder(it.key, it.title, it.subtitle) }
            parentId == "smart" -> MusicRepository.smartLists(all, Stats.state.value).map { folder(it.key, it.title, it.subtitle) }
            else -> {
                val group = (MusicRepository.albums(all) + MusicRepository.artists(all) + MusicRepository.smartLists(all, Stats.state.value))
                    .firstOrNull { it.key == parentId }
                (group?.songs ?: emptyList()).also { lastBrowsed = it }.map { it.toMediaItem() }
            }
        }
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(folder(ROOT, "Aurora"), params))

        override fun onGetChildren(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String,
            page: Int, pageSize: Int, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val items = children(parentId)
            val from = (page * pageSize).coerceIn(0, items.size)
            val to = (from + pageSize).coerceIn(from, items.size)
            LibraryResult.ofItemList(ImmutableList.copyOf(items.subList(from, to)), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            val song = mediaId.toLongOrNull()?.let { id -> songs().firstOrNull { it.id == id } }
            if (song != null) LibraryResult.ofItem(song.toMediaItem(), null)
            else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
        }

        // Items arriving from a controller lose their local URI; rebuild it from the MediaStore id.
        override fun onAddMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(mediaItems.map { resolve(it) }.toMutableList())

        // Picking one song in Android Auto queues the whole list it was picked from.
        override fun onSetMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
            startIndex: Int, startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            if (mediaItems.size == 1 && controller.packageName != packageName) {
                val idx = lastBrowsed.indexOfFirst { it.id.toString() == mediaItems[0].mediaId }
                if (idx >= 0) return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(lastBrowsed.map { it.toMediaItem() }, idx, startPositionMs)
                )
            }
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(mediaItems.map { resolve(it) }, startIndex, startPositionMs)
            )
        }

        // Headset button / widget / Bluetooth "play" while the app was closed: continue the last queue.
        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val saved = Settings.savedQueue() ?: throw UnsupportedOperationException("nothing to resume")
            val byId = songs().associateBy { it.id }
            val items = saved.first.mapNotNull { byId[it]?.toMediaItem() }
            if (items.isEmpty()) throw UnsupportedOperationException("queue gone")
            MediaSession.MediaItemsWithStartPosition(items, saved.second.coerceIn(0, items.size - 1), saved.third)
        }
    }

    private fun resolve(item: MediaItem): MediaItem =
        if (item.localConfiguration != null) item
        else item.mediaId.toLongOrNull()?.let { id ->
            item.buildUpon().setUri(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)).build()
        } ?: item

    // ---------------------------------------------------------------- lifecycle

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        instance = null
        saveState()
        Stats.flush()
        handler.removeCallbacksAndMessages(null)
        runCatching { (getSystemService(AUDIO_SERVICE) as AudioManager).unregisterAudioDeviceCallback(deviceCallback) }
        AudioFx.release()
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    companion object {
        private const val ROOT = "root"
        /** How early the widget switches to the next lyric line (launcher redraw delay). */
        private const val WIDGET_LEAD_MS = 250L
        @Volatile var instance: PlaybackService? = null
            private set
    }
}
