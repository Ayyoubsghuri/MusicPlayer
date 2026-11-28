package com.aurora.player.lyrics

import android.content.Context
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.util.Locale

/**
 * Translates synced lyrics line by line with Google ML Kit, on the device.
 * The language pack (~30 MB) downloads the first time; after that it works offline.
 */
object LyricTranslator {

    sealed interface Result {
        data class Done(val lyrics: Lyrics, val from: String) : Result
        data object SameLanguage : Result
        data object Unsupported : Result
        data object Failed : Result
    }

    val targets: List<Pair<String, String>> = listOf(
        "" to "Phone language",
        TranslateLanguage.ENGLISH to "English",
        TranslateLanguage.ARABIC to "Arabic",
        TranslateLanguage.FRENCH to "French",
        TranslateLanguage.SPANISH to "Spanish",
        TranslateLanguage.GERMAN to "German",
        TranslateLanguage.TURKISH to "Turkish",
        TranslateLanguage.PORTUGUESE to "Portuguese",
        TranslateLanguage.ITALIAN to "Italian",
        TranslateLanguage.KOREAN to "Korean",
        TranslateLanguage.JAPANESE to "Japanese",
    )

    fun resolveTarget(code: String): String =
        code.ifEmpty { TranslateLanguage.fromLanguageTag(Locale.getDefault().language) ?: TranslateLanguage.ENGLISH }

    private fun cacheFile(context: Context, songId: Long, target: String) =
        File(File(context.filesDir, "translations").apply { mkdirs() }, "${songId}_$target.json")

    suspend fun translate(context: Context, songId: Long, lyrics: Lyrics, targetCode: String): Result = withContext(Dispatchers.IO) {
        val target = resolveTarget(targetCode)
        val lines = lyrics.lines
        val texts = lines.map { if (it.isInterlude) "" else it.text }

        // cached?
        val cache = cacheFile(context, songId, target)
        if (cache.exists()) runCatching {
            val arr = JSONArray(cache.readText())
            if (arr.length() == texts.size) {
                val out = lines.mapIndexed { i, l -> if (l.isInterlude || l.translation != null) l else l.copy(translation = arr.optString(i).ifBlank { null }) }
                return@withContext Result.Done(lyrics.copy(lines = out), "cache")
            }
        }

        runCatching {
            val sample = texts.filter { it.isNotBlank() }.take(12).joinToString(" ")
            val lang = LanguageIdentification.getClient().identifyLanguage(sample).await()
            if (lang == "und") return@withContext Result.Unsupported
            val source = TranslateLanguage.fromLanguageTag(lang) ?: return@withContext Result.Unsupported
            if (source == target) return@withContext Result.SameLanguage

            val translator = Translation.getClient(
                TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build()
            )
            try {
                translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                val translated = texts.map { t -> if (t.isBlank()) "" else runCatching { translator.translate(t).await() }.getOrDefault("") }
                cache.writeText(JSONArray(translated).toString())
                val out = lines.mapIndexed { i, l ->
                    if (l.isInterlude || l.translation != null) l
                    else l.copy(translation = translated[i].takeIf { it.isNotBlank() && !it.equals(l.text, ignoreCase = true) })
                }
                Result.Done(lyrics.copy(lines = out), source)
            } finally {
                translator.close()
            }
        }.getOrDefault(Result.Failed)
    }
}
