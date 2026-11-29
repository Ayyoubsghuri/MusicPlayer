package com.aurora.player.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Size
import android.view.View
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.palette.graphics.Palette
import com.aurora.player.MainActivity
import com.aurora.player.R
import com.aurora.player.data.Settings
import com.aurora.player.playback.PlaybackService
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.Executors

/** Everything the widget shows. */
data class WidgetState(
    val title: String? = null,
    val artist: String? = null,
    val songId: Long? = null,
    val artUri: Uri? = null,
    val isPlaying: Boolean = false,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val liked: Boolean = false,
    /** Current lyric line (null = no synced lyrics). */
    val line: String? = null,
    val nextLine: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
)

/**
 * Home-screen player: artwork background (blurred / colour / glass / dark, adjustable opacity), live lyric line,
 * progress and controls. Small sizes get a one-row layout. Every button works even when Aurora is closed.
 */
class PlayerWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        Settings.init(context)
        render(context, current(context))
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
        Settings.init(context)
        render(context, current(context))
    }

    companion object {
        private val worker = Executors.newSingleThreadExecutor()
        @Volatile private var last: WidgetState? = null
        private var lastKey: String? = null
        private var art: Bitmap? = null
        private var blurred: Bitmap? = null
        private var tint: Int = 0xFF2A2326.toInt()
        private var idsCheckedAt = 0L
        private var lastRender = 0L
        private var hasIds = false

        const val ACTION_PLAY = "com.aurora.player.widget.PLAY"
        const val ACTION_NEXT = "com.aurora.player.widget.NEXT"
        const val ACTION_PREV = "com.aurora.player.widget.PREV"
        const val ACTION_SHUFFLE = "com.aurora.player.widget.SHUFFLE"
        const val ACTION_REPEAT = "com.aurora.player.widget.REPEAT"
        const val ACTION_LIKE = "com.aurora.player.widget.LIKE"

        private fun current(context: Context): WidgetState = last ?: run {
            val p = context.getSharedPreferences("aurora_widget", Context.MODE_PRIVATE)
            WidgetState(
                title = p.getString("title", null), artist = p.getString("artist", null),
                songId = p.getLong("song", -1).takeIf { it >= 0 },
                artUri = p.getString("art", null)?.let(Uri::parse),
            )
        }

        /** Cheap check (cached for 10 s) so the service doesn't build widgets nobody has placed. */
        fun hasWidgets(context: Context): Boolean {
            val now = System.currentTimeMillis()
            if (now - idsCheckedAt > 10_000) {
                idsCheckedAt = now
                hasIds = AppWidgetManager.getInstance(context)
                    .getAppWidgetIds(ComponentName(context, PlayerWidget::class.java)).isNotEmpty()
            }
            return hasIds
        }

        fun push(context: Context, state: WidgetState) {
            val app = context.applicationContext
            if (state == last) return
            val prev = last
            // Position alone ticks every second; only redraw for it every 5 s (keeps the widget light).
            val onlyProgress = prev != null && state.copy(positionMs = 0) == prev.copy(positionMs = 0)
            if (onlyProgress && System.currentTimeMillis() - lastRender < 5_000) return
            lastRender = System.currentTimeMillis()
            last = state
            if (!hasWidgets(app)) return
            if (prev?.songId != state.songId) {
                app.getSharedPreferences("aurora_widget", Context.MODE_PRIVATE).edit()
                    .putString("title", state.title).putString("artist", state.artist)
                    .putLong("song", state.songId ?: -1).putString("art", state.artUri?.toString()).apply()
            }
            // Same song, only text/progress/play state changed -> tiny partial update (much faster on the launcher)
            val small = prev != null && prev.songId == state.songId && prev.artUri == state.artUri &&
                prev.liked == state.liked && prev.shuffle == state.shuffle && prev.repeatMode == state.repeatMode
            if (small) renderPartial(app, state) else render(app, state)
        }

        private fun renderPartial(context: Context, s: WidgetState) {
            worker.execute {
                runCatching {
                    val mgr = AppWidgetManager.getInstance(context)
                    val ids = mgr.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))
                    val lyrics = Settings.widgetLyrics.value
                    for (id in ids) {
                        val h = mgr.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 200)
                        val large = h >= 140
                        val v = RemoteViews(context.packageName, if (large) R.layout.widget_player_large else R.layout.widget_player)
                        v.setImageViewResource(R.id.btn_play, if (s.isPlaying) R.drawable.ic_w_pause_dark else R.drawable.ic_w_play_dark)
                        val progress = if (s.durationMs > 0) (s.positionMs * 1000 / s.durationMs).toInt().coerceIn(0, 1000) else 0
                        v.setProgressBar(R.id.progress, 1000, progress, false)
                        if (large) {
                            v.setTextViewText(R.id.lyric, s.line ?: (if (s.title != null) "♪" else ""))
                            v.setTextViewText(R.id.lyric_next, s.nextLine ?: "")
                            v.setTextViewText(R.id.elapsed, time(s.positionMs))
                            v.setTextViewText(R.id.remaining, if (s.durationMs > 0) "-" + time(s.durationMs - s.positionMs) else "")
                        } else {
                            v.setTextViewText(R.id.lyric, (if (lyrics) s.line else null) ?: s.artist ?: "Tap play to continue")
                        }
                        mgr.partiallyUpdateAppWidget(id, v)
                    }
                }
            }
        }

        /** Re-draw with the latest settings (style / opacity / toggles changed). */
        fun refresh(context: Context) {
            idsCheckedAt = 0
            render(context.applicationContext, current(context))
        }

        private fun render(context: Context, s: WidgetState) {
            worker.execute {
                runCatching {
                    ensureArt(context, s)
                    val mgr = AppWidgetManager.getInstance(context)
                    val ids = mgr.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))
                    for (id in ids) {
                        val h = mgr.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 200)
                        mgr.updateAppWidget(id, build(context, s, large = h >= 140))
                    }
                }
            }
        }

        /** Builds the widget for a preview inside the app (call off the main thread is not needed; art may be stale). */
        fun preview(context: Context, large: Boolean): RemoteViews {
            val s = current(context)
            return build(context, s.copy(line = s.line ?: if (Settings.widgetLyrics.value) "Lyrics appear here as the song plays" else null), large)
        }

        fun preloadArt(context: Context) = worker.execute { runCatching { ensureArt(context, current(context)) } }

        private fun ensureArt(context: Context, s: WidgetState) {
            val key = "${s.songId}|${s.artUri}"
            if (key == lastKey) return
            lastKey = key
            val src = loadArt(context, s)
            art = src?.let { rounded(it) }
            blurred = src?.let { soften(it) }
            tint = src?.let { colorOf(it) } ?: 0xFF2A2326.toInt()
        }

        private fun build(context: Context, s: WidgetState, large: Boolean): RemoteViews {
            val v = RemoteViews(context.packageName, if (large) R.layout.widget_player_large else R.layout.widget_player)
            val opacity = (Settings.widgetOpacity.value.coerceIn(0, 100) * 255 / 100)

            // background style
            when (Settings.widgetStyle.value) {
                Settings.WidgetStyle.Blur -> {
                    val b = blurred
                    if (b != null) v.setImageViewBitmap(R.id.bg_art, b) else v.setImageViewBitmap(R.id.bg_art, solid(tint))
                    v.setInt(R.id.scrim, "setImageAlpha", opacity)
                }
                Settings.WidgetStyle.Color -> {
                    v.setImageViewBitmap(R.id.bg_art, solid(tint))
                    v.setInt(R.id.scrim, "setImageAlpha", opacity / 3)
                }
                Settings.WidgetStyle.Glass -> {
                    v.setImageViewBitmap(R.id.bg_art, solid(0x33FFFFFF))
                    v.setInt(R.id.scrim, "setImageAlpha", opacity / 2)
                }
                Settings.WidgetStyle.Dark -> {
                    v.setImageViewBitmap(R.id.bg_art, solid(0xFF121212.toInt()))
                    v.setInt(R.id.scrim, "setImageAlpha", 0)
                }
            }
            v.setInt(R.id.bg_art, "setImageAlpha", opacity)
            v.setInt(R.id.stroke, "setImageAlpha", if (opacity < 40) 160 else 255)

            v.setTextViewText(R.id.title, s.title ?: "Aurora")
            val showCover = Settings.widgetCover.value
            v.setViewVisibility(R.id.art, if (showCover) View.VISIBLE else View.GONE)
            if (art != null) v.setImageViewBitmap(R.id.art, art) else v.setImageViewResource(R.id.art, R.drawable.widget_art_placeholder)
            v.setImageViewResource(R.id.btn_play, if (s.isPlaying) R.drawable.ic_w_pause_dark else R.drawable.ic_w_play_dark)
            val progress = if (s.durationMs > 0) (s.positionMs * 1000 / s.durationMs).toInt().coerceIn(0, 1000) else 0
            v.setProgressBar(R.id.progress, 1000, progress, false)

            v.setOnClickPendingIntent(R.id.btn_play, action(context, ACTION_PLAY, 1))
            v.setOnClickPendingIntent(R.id.btn_next, action(context, ACTION_NEXT, 2))
            v.setOnClickPendingIntent(R.id.btn_prev, action(context, ACTION_PREV, 3))
            v.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            val lyrics = Settings.widgetLyrics.value
            if (large) {
                v.setTextViewText(R.id.artist, s.artist ?: "Tap play to continue")
                v.setViewVisibility(R.id.lyric_box, if (lyrics) View.VISIBLE else View.INVISIBLE)
                v.setTextViewText(R.id.lyric, s.line ?: (if (s.title != null) "♪" else ""))
                v.setTextViewText(R.id.lyric_next, s.nextLine ?: "")
                v.setTextViewText(R.id.elapsed, time(s.positionMs))
                v.setTextViewText(R.id.remaining, if (s.durationMs > 0) "-" + time(s.durationMs - s.positionMs) else "")
                v.setImageViewResource(R.id.btn_like, if (s.liked) R.drawable.ic_w_heart else R.drawable.ic_w_heart_outline)
                v.setImageViewResource(R.id.btn_repeat, if (s.repeatMode == Player.REPEAT_MODE_ONE) R.drawable.ic_w_repeat_one else R.drawable.ic_w_repeat)
                v.setInt(R.id.btn_shuffle, "setImageAlpha", if (s.shuffle) 255 else 110)
                v.setInt(R.id.btn_repeat, "setImageAlpha", if (s.repeatMode != Player.REPEAT_MODE_OFF) 255 else 110)
                v.setOnClickPendingIntent(R.id.btn_shuffle, action(context, ACTION_SHUFFLE, 4))
                v.setOnClickPendingIntent(R.id.btn_repeat, action(context, ACTION_REPEAT, 5))
                v.setOnClickPendingIntent(R.id.btn_like, action(context, ACTION_LIKE, 6))
            } else {
                v.setTextViewText(R.id.lyric, (if (lyrics) s.line else null) ?: s.artist ?: "Tap play to continue")
            }
            return v
        }

        private fun time(ms: Long): String {
            val t = (ms.coerceAtLeast(0) / 1000).toInt()
            return "%d:%02d".format(t / 60, t % 60)
        }

        private fun action(context: Context, action: String, request: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context, request,
                Intent(context, WidgetActionReceiver::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        /** Downloaded cover file, else the art embedded in the audio file (works on Android 10+), else the old album-art uri. */
        private fun loadArt(context: Context, s: WidgetState): Bitmap? {
            val uri = s.artUri
            if (uri != null && uri.scheme == "file") decode(context, uri)?.let { return it }
            if (Build.VERSION.SDK_INT >= 29 && s.songId != null) {
                runCatching {
                    val song = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, s.songId)
                    context.contentResolver.loadThumbnail(song, Size(320, 320), null)
                }.getOrNull()?.let { return it }
            }
            return uri?.let { decode(context, it) }
        }

        private fun decode(context: Context, uri: Uri): Bitmap? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 200) sample *= 2
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }.getOrNull()

        private fun rounded(src: Bitmap): Bitmap {
            val size = minOf(src.width, src.height).coerceAtMost(160)
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val scale = size.toFloat() / minOf(src.width, src.height)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(android.graphics.Matrix().apply {
                        setScale(scale, scale)
                        postTranslate(-(src.width * scale - size) / 2f, -(src.height * scale - size) / 2f)
                    })
                }
            }
            val r = size * 0.24f
            Canvas(out).drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), r, r, paint)
            return out
        }

        /** Very soft version of the art for the background (down- then up-scaling = blur). */
        private fun soften(src: Bitmap): Bitmap {
            val tiny = Bitmap.createScaledBitmap(src, 12, 12, true)
            val small = Bitmap.createScaledBitmap(tiny, 48, 48, true)
            return Bitmap.createScaledBitmap(small, 120, 120, true).copy(Bitmap.Config.ARGB_8888, true).also {
                Canvas(it).drawColor(0x26000000)
            }
        }

        private fun solid(color: Int): Bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

        private fun colorOf(bmp: Bitmap): Int {
            val p = Palette.from(bmp).generate()
            val sw = p.vibrantSwatch ?: p.dominantSwatch ?: return 0xFF2A2326.toInt()
            val hsl = sw.hsl.copyOf()
            if (hsl[1] < 0.12f) return 0xFF2B2A2A.toInt()
            hsl[1] = hsl[1].coerceAtMost(0.7f)
            hsl[2] = 0.36f
            return ColorUtils.HSLToColor(hsl)
        }
    }
}

/**
 * All widget buttons. If the player isn't running (Aurora was closed / another app played), it is started first,
 * the last queue is restored, then the action runs.
 */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        PlaybackService.instance?.let { it.onWidgetAction(action); return }

        val app = context.applicationContext
        val pending = goAsync()
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        future.addListener({
            val controller = runCatching { future.get() }.getOrNull()
            PlaybackService.instance?.onWidgetAction(action)
            // keep the connection a moment so playback can start and take over (foreground service), then let go
            Handler(Looper.getMainLooper()).postDelayed({
                controller?.release()
                pending.finish()
            }, 4_000)
        }, MoreExecutors.directExecutor())
    }
}
