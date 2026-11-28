package com.aurora.player.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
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
import android.os.Bundle
import android.view.KeyEvent
import android.widget.RemoteViews
import androidx.media3.common.Player
import androidx.media3.session.MediaButtonReceiver
import com.aurora.player.MainActivity
import com.aurora.player.R
import com.aurora.player.playback.PlaybackService
import java.util.concurrent.Executors

/** Everything the widget shows. */
data class WidgetState(
    val title: String? = null,
    val artist: String? = null,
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
 * Home-screen player: blurred artwork background, live lyric line, progress and controls.
 * Small sizes get a one-row layout, taller sizes get the full card.
 */
class PlayerWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val p = context.getSharedPreferences("aurora_widget", Context.MODE_PRIVATE)
        render(
            context,
            last ?: WidgetState(
                title = p.getString("title", null), artist = p.getString("artist", null),
                artUri = p.getString("art", null)?.let(Uri::parse),
            ),
        )
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle) {
        render(context, last ?: WidgetState())
    }

    companion object {
        private val worker = Executors.newSingleThreadExecutor()
        @Volatile private var last: WidgetState? = null
        private var lastKey: String? = null
        private var art: Bitmap? = null
        private var bg: Bitmap? = null
        private var idsCheckedAt = 0L
        private var lastRender = 0L
        private var hasIds = false

        const val ACTION_SHUFFLE = "com.aurora.player.widget.SHUFFLE"
        const val ACTION_REPEAT = "com.aurora.player.widget.REPEAT"
        const val ACTION_LIKE = "com.aurora.player.widget.LIKE"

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
            if (prev?.title != state.title || prev?.artUri != state.artUri) {
                app.getSharedPreferences("aurora_widget", Context.MODE_PRIVATE).edit()
                    .putString("title", state.title).putString("artist", state.artist)
                    .putString("art", state.artUri?.toString()).apply()
            }
            render(app, state)
        }

        private fun render(context: Context, s: WidgetState) {
            worker.execute {
                runCatching {
                    val key = s.artUri?.toString()
                    if (key != lastKey) {
                        lastKey = key
                        val src = s.artUri?.let { loadBitmap(context, it) }
                        art = src?.let { rounded(it, 14f) }
                        bg = src?.let { soften(it) }
                    }
                    val mgr = AppWidgetManager.getInstance(context)
                    val ids = mgr.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))
                    for (id in ids) {
                        val h = mgr.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 200)
                        mgr.updateAppWidget(id, build(context, s, large = h >= 140))
                    }
                }
            }
        }

        private fun build(context: Context, s: WidgetState, large: Boolean): RemoteViews {
            val v = RemoteViews(context.packageName, if (large) R.layout.widget_player_large else R.layout.widget_player)
            v.setTextViewText(R.id.title, s.title ?: "Aurora")
            if (art != null) v.setImageViewBitmap(R.id.art, art) else v.setImageViewResource(R.id.art, R.drawable.widget_art_placeholder)
            if (bg != null) v.setImageViewBitmap(R.id.bg_art, bg) else v.setImageViewResource(R.id.bg_art, R.drawable.widget_root_bg)
            v.setImageViewResource(R.id.btn_play, if (s.isPlaying) R.drawable.ic_w_pause_dark else R.drawable.ic_w_play_dark)
            val progress = if (s.durationMs > 0) (s.positionMs * 1000 / s.durationMs).toInt().coerceIn(0, 1000) else 0
            v.setProgressBar(R.id.progress, 1000, progress, false)

            v.setOnClickPendingIntent(R.id.btn_play, mediaButton(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 1))
            v.setOnClickPendingIntent(R.id.btn_next, mediaButton(context, KeyEvent.KEYCODE_MEDIA_NEXT, 2))
            v.setOnClickPendingIntent(R.id.btn_prev, mediaButton(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS, 3))
            v.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )

            if (large) {
                v.setTextViewText(R.id.artist, s.artist ?: "Tap to start listening")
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
                v.setTextViewText(R.id.lyric, s.line ?: s.artist ?: "Tap to start listening")
            }
            return v
        }

        private fun time(ms: Long): String {
            val t = (ms.coerceAtLeast(0) / 1000).toInt()
            return "%d:%02d".format(t / 60, t % 60)
        }

        private fun mediaButton(context: Context, keyCode: Int, request: Int): PendingIntent {
            val intent = Intent(Intent.ACTION_MEDIA_BUTTON)
                .setComponent(ComponentName(context, MediaButtonReceiver::class.java))
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            return PendingIntent.getBroadcast(context, request, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        private fun action(context: Context, action: String, request: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context, request,
                Intent(context, WidgetActionReceiver::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        private fun loadBitmap(context: Context, uri: Uri): Bitmap? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 200) sample *= 2
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }.getOrNull()

        private fun rounded(src: Bitmap, radiusDp: Float): Bitmap {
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
            val r = radiusDp / 54f * size
            Canvas(out).drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), r, r, paint)
            return out
        }

        /** Very soft, slightly darkened version of the art for the background (down- then up-scaling = blur). */
        private fun soften(src: Bitmap): Bitmap {
            val tiny = Bitmap.createScaledBitmap(src, 12, 12, true)
            val small = Bitmap.createScaledBitmap(tiny, 48, 48, true)
            val big = Bitmap.createScaledBitmap(small, 120, 120, true)
            val c = Canvas(big)
            c.drawColor(0x33000000)
            return big
        }
    }
}

/** Shuffle / repeat / like buttons on the widget. */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PlaybackService.instance?.onWidgetAction(intent.action ?: return)
    }
}
