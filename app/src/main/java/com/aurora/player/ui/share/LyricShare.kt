package com.aurora.player.ui.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.aurora.player.R
import com.aurora.player.data.Song
import com.aurora.player.ui.ArtColors
import com.aurora.player.ui.withLightness
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Renders a lyric line as a 1080×1350 card (art, line, song) and opens the share sheet. */
object LyricShare {

    suspend fun share(context: Context, song: Song, line: String, translation: String?, colors: ArtColors) {
        val art = runCatching {
            val req = ImageRequest.Builder(context).data(song.artworkUri).size(600).allowHardware(false).build()
            (SingletonImageLoader.get(context).execute(req) as? SuccessResult)?.image?.toBitmap()
        }.getOrNull()

        val file = withContext(Dispatchers.Default) {
            val w = 1080
            val h = 1350
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val bg = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, w * 0.3f, h.toFloat(),
                    intArrayOf(colors.vibrant.withLightness(0.42f).toArgb(), colors.card.toArgb(), colors.deep.toArgb()),
                    floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
                )
            }
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)

            val pad = 96f
            val bold = ResourcesCompat.getFont(context, R.font.inter_800)
            val medium = ResourcesCompat.getFont(context, R.font.inter_500)

            // artwork + song info header
            val artSize = 168f
            if (art != null) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                        val s = artSize / minOf(art.width, art.height)
                        setLocalMatrix(Matrix().apply { setScale(s, s); postTranslate(pad, pad) })
                    }
                }
                c.drawRoundRect(RectF(pad, pad, pad + artSize, pad + artSize), 28f, 28f, p)
            }
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 46f; typeface = bold }
            val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xC8FFFFFF.toInt(); textSize = 40f; typeface = medium }
            val tx = pad + (if (art != null) artSize + 36f else 0f)
            val maxW = w - tx - pad
            c.drawText(ellipsize(song.title, titlePaint, maxW), tx, pad + 74f, titlePaint)
            c.drawText(ellipsize(song.artist, subPaint, maxW), tx, pad + 128f, subPaint)

            // the lyric itself, big and bold
            val lyricPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); typeface = bold; letterSpacing = -0.02f }
            val textW = (w - pad * 2).toInt()
            var size = 104f
            var layout: StaticLayout
            while (true) {
                lyricPaint.textSize = size
                layout = StaticLayout.Builder.obtain(line, 0, line.length, lyricPaint, textW)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.05f).build()
                if (layout.height < h * 0.5f || size < 48f) break
                size -= 6f
            }
            val transPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3FFFFFF.toInt(); typeface = medium; textSize = size * 0.5f }
            val trans = translation?.let {
                StaticLayout.Builder.obtain(it, 0, it.length, transPaint, textW).setLineSpacing(0f, 1.1f).build()
            }
            val blockH = layout.height + (trans?.let { it.height + 28 } ?: 0)
            val top = (h - blockH) / 2f + 60f
            c.save(); c.translate(pad, top); layout.draw(c); c.restore()
            if (trans != null) { c.save(); c.translate(pad, top + layout.height + 28f); trans.draw(c); c.restore() }

            // footer
            val foot = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt(); textSize = 34f; typeface = medium; letterSpacing = 0.12f }
            c.drawText("AURORA", pad, h - pad, foot)

            val dir = File(context.cacheDir, "share").apply { mkdirs() }
            File(dir, "lyric.png").also { f -> f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }

        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, "“$line” — ${song.title}, ${song.artist}")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share lyric").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun ellipsize(text: String, paint: TextPaint, width: Float) =
        android.text.TextUtils.ellipsize(text, paint, width, android.text.TextUtils.TruncateAt.END).toString()
}
