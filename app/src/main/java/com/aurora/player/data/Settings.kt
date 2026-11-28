package com.aurora.player.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** App-wide preferences, observable from both the UI and the playback service (same process). */
object Settings {
    private lateinit var prefs: SharedPreferences

    private val _crossfadeMs = MutableStateFlow(0)
    val crossfadeMs: StateFlow<Int> = _crossfadeMs.asStateFlow()

    private val _leveling = MutableStateFlow(false)
    val leveling: StateFlow<Boolean> = _leveling.asStateFlow()

    private val _speed = MutableStateFlow(1f)
    val speed: StateFlow<Float> = _speed.asStateFlow()

    private val _pitch = MutableStateFlow(1f)
    val pitch: StateFlow<Float> = _pitch.asStateFlow()

    private val _minDurationSec = MutableStateFlow(30)
    val minDurationSec: StateFlow<Int> = _minDurationSec.asStateFlow()

    private val _hideVoiceNotes = MutableStateFlow(true)
    val hideVoiceNotes: StateFlow<Boolean> = _hideVoiceNotes.asStateFlow()

    private val _expandedCard = MutableStateFlow(false)
    val expandedCard: StateFlow<Boolean> = _expandedCard.asStateFlow()

    private val _animatedArt = MutableStateFlow(true)
    val animatedArt: StateFlow<Boolean> = _animatedArt.asStateFlow()

    private val _showTranslation = MutableStateFlow(true)
    val showTranslation: StateFlow<Boolean> = _showTranslation.asStateFlow()

    private val _eqEnabled = MutableStateFlow(false)
    val eqEnabled: StateFlow<Boolean> = _eqEnabled.asStateFlow()

    // ---- home-screen widget look ----
    enum class WidgetStyle(val label: String) { Blur("Blurred cover"), Color("Cover color"), Glass("Glass"), Dark("Dark") }

    private val _widgetStyle = MutableStateFlow(WidgetStyle.Blur)
    val widgetStyle: StateFlow<WidgetStyle> = _widgetStyle.asStateFlow()
    private val _widgetOpacity = MutableStateFlow(100)
    /** 0 = fully transparent background, 100 = solid. */
    val widgetOpacity: StateFlow<Int> = _widgetOpacity.asStateFlow()
    private val _widgetLyrics = MutableStateFlow(true)
    val widgetLyrics: StateFlow<Boolean> = _widgetLyrics.asStateFlow()
    private val _widgetCover = MutableStateFlow(true)
    val widgetCover: StateFlow<Boolean> = _widgetCover.asStateFlow()

    fun setWidgetStyle(v: WidgetStyle) { _widgetStyle.value = v; prefs.edit().putString("w_style", v.name).apply() }
    fun setWidgetOpacity(v: Int) { _widgetOpacity.value = v; prefs.edit().putInt("w_opacity", v).apply() }
    fun setWidgetLyrics(v: Boolean) { _widgetLyrics.value = v; prefs.edit().putBoolean("w_lyrics", v).apply() }
    fun setWidgetCover(v: Boolean) { _widgetCover.value = v; prefs.edit().putBoolean("w_cover", v).apply() }

    // ---- lyrics look ----
    enum class LyricFont(val label: String) { Inter("Bold"), Serif("Serif"), Mono("Mono"), Condensed("Condensed"), Light("Light") }
    enum class LyricColor(val label: String) { White("White"), Cream("Warm"), Cover("Cover color") }

    private val _lyricFont = MutableStateFlow(LyricFont.Inter)
    val lyricFont: StateFlow<LyricFont> = _lyricFont.asStateFlow()
    private val _lyricSize = MutableStateFlow(1f)
    val lyricSize: StateFlow<Float> = _lyricSize.asStateFlow()
    private val _lyricColor = MutableStateFlow(LyricColor.White)
    val lyricColor: StateFlow<LyricColor> = _lyricColor.asStateFlow()

    fun setLyricFont(v: LyricFont) { _lyricFont.value = v; prefs.edit().putString("l_font", v.name).apply() }
    fun setLyricSize(v: Float) { _lyricSize.value = v; prefs.edit().putFloat("l_size", v).apply() }
    fun setLyricColor(v: LyricColor) { _lyricColor.value = v; prefs.edit().putString("l_color", v.name).apply() }

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("aurora", Context.MODE_PRIVATE)
        _crossfadeMs.value = prefs.getInt("crossfade_ms", 0)
        _leveling.value = prefs.getBoolean("leveling", false)
        _speed.value = prefs.getFloat("speed", 1f)
        _pitch.value = prefs.getFloat("pitch", 1f)
        _minDurationSec.value = prefs.getInt("min_duration", 30)
        _hideVoiceNotes.value = prefs.getBoolean("hide_voice", true)
        _expandedCard.value = prefs.getBoolean("expanded_card", false)
        _animatedArt.value = prefs.getBoolean("animated_art", true)
        _showTranslation.value = prefs.getBoolean("show_translation", true)
        _eqEnabled.value = prefs.getBoolean("eq_enabled", false)
        _widgetStyle.value = runCatching { WidgetStyle.valueOf(prefs.getString("w_style", "Blur")!!) }.getOrDefault(WidgetStyle.Blur)
        _widgetOpacity.value = prefs.getInt("w_opacity", 100)
        _widgetLyrics.value = prefs.getBoolean("w_lyrics", true)
        _widgetCover.value = prefs.getBoolean("w_cover", true)
        _lyricFont.value = runCatching { LyricFont.valueOf(prefs.getString("l_font", "Inter")!!) }.getOrDefault(LyricFont.Inter)
        _lyricSize.value = prefs.getFloat("l_size", 1f)
        _lyricColor.value = runCatching { LyricColor.valueOf(prefs.getString("l_color", "White")!!) }.getOrDefault(LyricColor.White)
    }

    val raw: SharedPreferences get() = prefs

    fun setCrossfade(ms: Int) { _crossfadeMs.value = ms; prefs.edit().putInt("crossfade_ms", ms).apply() }
    fun setLeveling(on: Boolean) { _leveling.value = on; prefs.edit().putBoolean("leveling", on).apply() }
    fun setSpeed(v: Float) { _speed.value = v; prefs.edit().putFloat("speed", v).apply() }
    fun setPitch(v: Float) { _pitch.value = v; prefs.edit().putFloat("pitch", v).apply() }
    fun setMinDuration(sec: Int) { _minDurationSec.value = sec; prefs.edit().putInt("min_duration", sec).apply() }
    fun setHideVoiceNotes(on: Boolean) { _hideVoiceNotes.value = on; prefs.edit().putBoolean("hide_voice", on).apply() }
    fun setExpandedCard(on: Boolean) { _expandedCard.value = on; prefs.edit().putBoolean("expanded_card", on).apply() }
    fun setAnimatedArt(on: Boolean) { _animatedArt.value = on; prefs.edit().putBoolean("animated_art", on).apply() }
    fun setShowTranslation(on: Boolean) { _showTranslation.value = on; prefs.edit().putBoolean("show_translation", on).apply() }
    fun setEqEnabled(on: Boolean) { _eqEnabled.value = on; prefs.edit().putBoolean("eq_enabled", on).apply() }

    // --- per-song lyric timing offset (ms; positive = lyrics later) ---
    fun lyricOffset(songId: Long): Long = prefs.getLong("lyr_ofs_$songId", 0L)
    fun setLyricOffset(songId: Long, ms: Long) { prefs.edit().putLong("lyr_ofs_$songId", ms).apply() }

    // --- last queue, for restoring after restart / playback resumption ---
    fun saveQueue(ids: List<Long>, index: Int, positionMs: Long) {
        prefs.edit()
            .putString("queue_ids", ids.joinToString(","))
            .putInt("queue_index", index)
            .putLong("queue_pos", positionMs)
            .apply()
    }

    fun savedQueue(): Triple<List<Long>, Int, Long>? {
        val ids = prefs.getString("queue_ids", null)?.split(',')?.mapNotNull { it.toLongOrNull() }
        if (ids.isNullOrEmpty()) return null
        return Triple(ids, prefs.getInt("queue_index", 0).coerceIn(0, ids.size - 1), prefs.getLong("queue_pos", 0L))
    }

    // --- resume position for long tracks (podcasts, mixes, audiobooks) ---
    fun resumePosition(songId: Long): Long = prefs.getLong("resume_$songId", 0L)
    fun setResumePosition(songId: Long, ms: Long) {
        if (ms <= 0) prefs.edit().remove("resume_$songId").apply()
        else prefs.edit().putLong("resume_$songId", ms).apply()
    }
}

/** Sleep timer shared between the UI and the service. */
object SleepTimer {
    data class State(val endsAt: Long = 0L, val finishSong: Boolean = true, val waitingForSongEnd: Boolean = false) {
        val active get() = endsAt > 0L || waitingForSongEnd
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun start(minutes: Int, finishSong: Boolean) {
        _state.value = State(System.currentTimeMillis() + minutes * 60_000L, finishSong)
    }

    /** Stop after the current song only. */
    fun endOfSong() { _state.value = State(0L, true, waitingForSongEnd = true) }

    fun cancel() { _state.value = State() }

    internal fun set(s: State) { _state.value = s }
}
