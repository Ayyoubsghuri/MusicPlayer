package com.aurora.player.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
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
import android.view.KeyEvent
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import androidx.media3.session.MediaButtonReceiver
import androidx.palette.graphics.Palette
import com.aurora.player.MainActivity
import com.aurora.player.R
import java.util.concurrent.Executors

/** Home-screen card: artwork, title, artist and controls, tinted from the album art. */
class PlayerWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val p = context.getSharedPreferences("aurora_widget", Context.MODE_PRIVATE)
        render(
            context,
            p.getString("title", null), p.getString("artist", null),
            p.getString("art", null)?.let(Uri::parse), false,
        )
    }

    companion object {
        private val worker = Executors.newSingleThreadExecutor()
        private var lastKey: String? = null
        private var lastArt: Bitmap? = null
        private var lastColor: Int = 0xFF3A2A24.toInt()

        fun push(context: Context, title: String?, artist: String?, artUri: Uri?, isPlaying: Boolean) {
            val app = context.applicationContext
            val ids = AppWidgetManager.getInstance(app).getAppWidgetIds(ComponentName(app, PlayerWidget::class.java))
            if (ids.isEmpty()) return
            app.getSharedPreferences("aurora_widget", Context.MODE_PRIVATE).edit()
                .putString("title", title).putString("artist", artist).putString("art", artUri?.toString()).apply()
            render(app, title, artist, artUri, isPlaying)
        }

        private fun render(context: Context, title: String?, artist: String?, artUri: Uri?, isPlaying: Boolean) {
            worker.execute {
                runCatching {
                    val key = artUri?.toString()
                    if (key != lastKey) {
                        lastKey = key
                        val bmp = artUri?.let { loadBitmap(context, it) }
                        lastArt = bmp?.let { rounded(it, 36f) }
                        lastColor = bmp?.let { tint(it) } ?: 0xFF3A2A24.toInt()
                    }
                    val views = RemoteViews(context.packageName, R.layout.widget_player)
                    views.setTextViewText(R.id.title, title ?: "Aurora")
                    views.setTextViewText(R.id.artist, artist ?: "Tap to start listening")
                    views.setInt(R.id.bg, "setColorFilter", lastColor)
                    if (lastArt != null) views.setImageViewBitmap(R.id.art, lastArt)
                    else views.setImageViewResource(R.id.art, R.drawable.widget_art_placeholder)
                    views.setImageViewResource(R.id.btn_play, if (isPlaying) R.drawable.ic_w_pause else R.drawable.ic_w_play)

                    views.setOnClickPendingIntent(R.id.btn_play, mediaButton(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 1))
                    views.setOnClickPendingIntent(R.id.btn_next, mediaButton(context, KeyEvent.KEYCODE_MEDIA_NEXT, 2))
                    views.setOnClickPendingIntent(R.id.btn_prev, mediaButton(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS, 3))
                    views.setOnClickPendingIntent(
                        R.id.widget_root,
                        PendingIntent.getActivity(
                            context, 0, Intent(context, MainActivity::class.java),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        ),
                    )
                    val mgr = AppWidgetManager.getInstance(context)
                    mgr.updateAppWidget(ComponentName(context, PlayerWidget::class.java), views)
                }
            }
        }

        private fun mediaButton(context: Context, keyCode: Int, request: Int): PendingIntent {
            val intent = Intent(Intent.ACTION_MEDIA_BUTTON)
                .setComponent(ComponentName(context, MediaButtonReceiver::class.java))
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            return PendingIntent.getBroadcast(context, request, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        private fun loadBitmap(context: Context, uri: Uri): Bitmap? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 256) sample *= 2
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }.getOrNull()

        private fun rounded(src: Bitmap, radius: Float): Bitmap {
            val size = minOf(src.width, src.height)
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(android.graphics.Matrix().apply {
                        setTranslate(-(src.width - size) / 2f, -(src.height - size) / 2f)
                    })
                }
            }
            Canvas(out).drawRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), radius * size / 256f, radius * size / 256f, paint)
            return out
        }

        private fun tint(bmp: Bitmap): Int {
            val p = Palette.from(bmp).generate()
            val sw = p.vibrantSwatch ?: p.dominantSwatch ?: return 0xFF3A2A24.toInt()
            val hsl = sw.hsl.copyOf()
            if (hsl[1] < 0.12f) return 0xFF2B2A2A.toInt()
            hsl[1] = hsl[1].coerceAtMost(0.75f)
            hsl[2] = 0.40f
            return ColorUtils.HSLToColor(hsl)
        }
    }
}
