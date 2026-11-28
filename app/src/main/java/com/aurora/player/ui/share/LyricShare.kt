package com.aurora.player.ui.share

import android.content.ContentValues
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
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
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

enum class CardFormat(val label: String, val w: Int, val h: Int) {
    Story("Story", 1080, 1920), Post("Post", 1080, 1350), Square("Square", 1080, 1080)
}

enum class CardBackground(val label: String) { Gradient("Album colors"), Blur("Blurred cover"), Photo("Cover photo"), Solid("Solid") }

enum class CardFont(val label: String) { Bold("Bold"), Serif("Serif"), Mono("Mono"), Condensed("Condensed"), Light("Light"), Script("Script") }

data class CardStyle(
    val format: CardFormat = CardFormat.Story,
    val background: CardBackground = CardBackground.Gradient,
    val solidColor: Int = 0xFF111111.toInt(),
    val font: CardFont = CardFont.Bold,
    val textColor: Int = 0xFFFFFFFF.toInt(),
    val centered: Boolean = false,
    val size: Float = 1f,
    val showSong: Boolean = true,
    val showTranslation: Boolean = true,
)

/** Lyric cards: one or more lines, rendered as an image to share or save. */
object LyricShare {

    suspend fun loadArt(context: Context, song: Song): Bitmap? = runCatching {
        val req = ImageRequest.Builder(context).data(song.artworkUri).size(800).allowHardware(false).build()
        (SingletonImageLoader.get(context).execute(req) as? SuccessResult)?.image?.toBitmap()
    }.getOrNull()

    fun typeface(context: Context, font: CardFont): Typeface = when (font) {
        CardFont.Bold -> ResourcesCompat.getFont(context, R.font.inter_800) ?: Typeface.DEFAULT_BOLD
        CardFont.Light -> ResourcesCompat.getFont(context, R.font.inter_400) ?: Typeface.DEFAULT
        CardFont.Mono -> ResourcesCompat.getFont(context, R.font.jetbrains_mono_500) ?: Typeface.MONOSPACE
        CardFont.Serif -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
        CardFont.Condensed -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
        CardFont.Script -> Typeface.create("cursive", Typeface.BOLD)
    }

    /** Arabic counterpart of each card font. */
    fun arabicTypeface(context: Context, font: CardFont): Typeface = when (font) {
        CardFont.Serif -> ResourcesCompat.getFont(context, R.font.amiri_700)
        CardFont.Script -> ResourcesCompat.getFont(context, R.font.aref_ruqaa_700)
        CardFont.Light -> ResourcesCompat.getFont(context, R.font.cairo_500)
        CardFont.Condensed -> ResourcesCompat.getFont(context, R.font.cairo_700)
        else -> ResourcesCompat.getFont(context, R.font.cairo_800)
    } ?: typeface(context, font)

    /** Draws the card. Safe to call off the main thread. */
    fun render(
        context: Context,
        song: Song,
        lines: List<Pair<String, String?>>,
        style: CardStyle,
        art: Bitmap?,
        colors: ArtColors,
        scale: Float = 1f,
    ): Bitmap {
        val w = (style.format.w * scale).toInt()
        val h = (style.format.h * scale).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        // background
        when (style.background) {
            CardBackground.Gradient -> c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                shader = LinearGradient(
                    0f, 0f, w * 0.3f, h.toFloat(),
                    intArrayOf(colors.vibrant.withLightness(0.42f).toArgb(), colors.card.toArgb(), colors.deep.toArgb()),
                    floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
                )
            })
            CardBackground.Solid -> c.drawColor(style.solidColor)
            CardBackground.Blur, CardBackground.Photo -> {
                c.drawColor(colors.deep.toArgb())
                if (art != null) {
                    val src = if (style.background == CardBackground.Blur) {
                        val tiny = Bitmap.createScaledBitmap(art, 10, 10, true)
                        Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(tiny, 40, 40, true), 160, 160, true)
                    } else art
                    val s = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
                    val m = Matrix().apply { setScale(s, s); postTranslate((w - src.width * s) / 2f, (h - src.height * s) / 2f) }
                    c.drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
                    // keep text readable
                    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
                        shader = LinearGradient(
                            0f, 0f, 0f, h.toFloat(),
                            intArrayOf(0x33000000, 0x66000000, 0xB3000000.toInt()), null, Shader.TileMode.CLAMP,
                        )
                    })
                }
            }
        }

        val pad = 96f * scale
        val medium = ResourcesCompat.getFont(context, R.font.inter_500)
        val bold = ResourcesCompat.getFont(context, R.font.inter_800)
        val text = style.textColor
        val sub = (text and 0x00FFFFFF) or (0xB3 shl 24)
        val faint = (text and 0x00FFFFFF) or (0x80 shl 24)

        // song header
        var headerBottom = pad
        if (style.showSong) {
            val artSize = 150f * scale
            if (art != null) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                        val s = artSize / minOf(art.width, art.height)
                        setLocalMatrix(Matrix().apply { setScale(s, s); postTranslate(pad, pad) })
                    }
                }
                c.drawRoundRect(RectF(pad, pad, pad + artSize, pad + artSize), 24f * scale, 24f * scale, p)
            }
            val tx = pad + (if (art != null) artSize + 32f * scale else 0f)
            val maxW = w - tx - pad
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = text; textSize = 44f * scale; typeface = bold }
            val sp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = sub; textSize = 38f * scale; typeface = medium }
            if (com.aurora.player.ui.theme.hasArabic(song.title)) tp.typeface = arabicTypeface(context, CardFont.Bold)
            if (com.aurora.player.ui.theme.hasArabic(song.artist)) sp.typeface = ResourcesCompat.getFont(context, R.font.cairo_500)
            c.drawText(ellipsize(song.title, tp, maxW), tx, pad + 66f * scale, tp)
            c.drawText(ellipsize(song.artist, sp, maxW), tx, pad + 118f * scale, sp)
            headerBottom = pad + artSize
        }

        // lyrics block, auto-fitted
        val face = typeface(context, style.font)
        val textW = (w - pad * 2).toInt()
        val footerH = 90f * scale
        val available = h - headerBottom - pad - footerH - 40f * scale
        val align = if (style.centered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL
        var size = 96f * scale * style.size
        var blocks: List<Pair<StaticLayout, StaticLayout?>>
        val gap = 36f * scale
        while (true) {
            val lp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = text; typeface = face; textSize = size; letterSpacing = -0.01f }
            val trp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = faint; typeface = medium; textSize = size * 0.48f }
            blocks = lines.map { (line, tr) ->
                val linePaint = if (com.aurora.player.ui.theme.hasArabic(line))
                    TextPaint(lp).apply { typeface = arabicTypeface(context, style.font); letterSpacing = 0f } else lp
                val main = StaticLayout.Builder.obtain(line, 0, line.length, linePaint, textW).setAlignment(align).setLineSpacing(0f, 1.06f).build()
                val trans = if (style.showTranslation && !tr.isNullOrBlank())
                    StaticLayout.Builder.obtain(tr, 0, tr.length, trp, textW).setAlignment(align).setLineSpacing(0f, 1.08f).build() else null
                main to trans
            }
            val total = blocks.sumOf { (m, t) -> m.height + (t?.height?.plus((12 * scale).toInt()) ?: 0) } + gap * (blocks.size - 1)
            if (total <= available || size < 34f * scale) break
            size -= 4f * scale
        }
        val total = blocks.sumOf { (m, t) -> m.height + (t?.height?.plus((12 * scale).toInt()) ?: 0) } + gap * (blocks.size - 1)
        var y = headerBottom + 40f * scale + (available - total) / 2f
        for ((m, t) in blocks) {
            c.save(); c.translate(pad, y); m.draw(c); c.restore()
            y += m.height
            if (t != null) { y += 12f * scale; c.save(); c.translate(pad, y); t.draw(c); c.restore(); y += t.height }
            y += gap
        }

        // footer
        val foot = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = faint; textSize = 32f * scale; typeface = medium; letterSpacing = 0.14f }
        c.drawText("AURORA", pad, h - pad, foot)
        return bmp
    }

    private fun writeTemp(context: Context, bmp: Bitmap): File {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        return File(dir, "lyrics.png").also { f -> f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    suspend fun share(context: Context, bmp: Bitmap, song: Song, lines: List<String>) {
        val file = withContext(Dispatchers.IO) { writeTemp(context, bmp) }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, lines.joinToString("\n") + "\n— ${song.title}, ${song.artist}")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share lyrics").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Saves into Pictures/Aurora (visible in the Gallery). */
    suspend fun saveToGallery(context: Context, bmp: Bitmap): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val name = "Aurora_lyrics_${System.currentTimeMillis()}.png"
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Aurora")
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
                context.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                true
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Aurora").apply { mkdirs() }
                File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                true
            }
        }.getOrDefault(false)
    }

    private fun ellipsize(text: String, paint: TextPaint, width: Float) =
        android.text.TextUtils.ellipsize(text, paint, width, android.text.TextUtils.TruncateAt.END).toString()
}
