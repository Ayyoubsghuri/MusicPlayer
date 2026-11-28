package com.aurora.player.lyrics

import androidx.compose.runtime.Immutable

@Immutable
data class LyricWord(val text: String, val startMs: Long, val endMs: Long)

@Immutable
data class LyricLine(
    val startMs: Long,
    /** When the last word finishes being sung. */
    val endMs: Long,
    val text: String,
    val words: List<LyricWord>,
    /** An instrumental gap — rendered as the three breathing dots. */
    val isInterlude: Boolean = false,
    /** Translation / romanization line (LRC files that repeat a timestamp carry it on the second line). */
    val translation: String? = null,
)

@Immutable
data class Lyrics(val lines: List<LyricLine>, val synced: Boolean) {

    /** Index of the line that is "current" at [ms]: the last line whose start has passed. */
    fun activeIndex(ms: Long): Int {
        if (!synced || lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.lastIndex
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= ms) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }
}

object LrcParser {
    private val timeTag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val wordTag = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")
    private val offsetTag = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val metaTag = Regex("""^\[[a-zA-Z]+:.*]$""")

    private const val INTERLUDE_MIN_MS = 4_500L

    private fun toMs(m: String, s: String, frac: String?): Long {
        val f = when (frac?.length) {
            null, 0 -> 0L
            1 -> frac.toLong() * 100
            2 -> frac.toLong() * 10
            else -> frac.take(3).toLong()
        }
        return m.toLong() * 60_000 + s.toLong() * 1000 + f
    }

    private data class Raw(val start: Long, val text: String, val wordTimes: List<Pair<Long, String>>?)

    fun parse(source: String, durationMs: Long = 0): Lyrics? {
        val text = source.replace("\r", "")
        if (text.isBlank()) return null
        val offset = offsetTag.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L

        val raws = ArrayList<Raw>()
        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            val tags = timeTag.findAll(line).toList()
            if (tags.isEmpty() || tags.first().range.first != 0) continue
            // Leading timestamps may repeat: [00:12.00][01:30.00]chorus
            var body = line
            val starts = ArrayList<Long>()
            while (true) {
                val m = timeTag.find(body) ?: break
                if (m.range.first != 0) break
                starts += toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                body = body.substring(m.range.last + 1)
            }
            val words = parseWordTags(body)
            val plain = wordTag.replace(body, "").replace(Regex("\\s+"), " ").trim()
            starts.forEach { raws += Raw((it - offset).coerceAtLeast(0), plain, words) }
        }

        if (raws.isEmpty()) {
            // Unsynced plain lyrics.
            val lines = text.lines()
                .filterNot { metaTag.matches(it.trim()) }
                .map { it.trim() }
                .dropWhile { it.isEmpty() }
            if (lines.isEmpty()) return null
            return Lyrics(lines.map { LyricLine(0, 0, it, emptyList()) }, synced = false)
        }

        raws.sortBy { it.start } // stable: keeps file order for equal timestamps
        // Two lines with the same timestamp = original + translation.
        val translations = HashMap<Int, String>()
        run {
            val merged = ArrayList<Raw>()
            for (r in raws) {
                val prev = merged.lastOrNull()
                if (prev != null && prev.start == r.start && prev.text.isNotEmpty() && r.text.isNotEmpty() && merged.lastIndex !in translations) {
                    translations[merged.lastIndex] = r.text
                } else merged += r
            }
            raws.clear(); raws.addAll(merged)
        }
        val out = ArrayList<LyricLine>()
        val end = if (durationMs > 0) durationMs else raws.last().start + 6_000

        if (raws.first().start >= INTERLUDE_MIN_MS) {
            out += LyricLine(0, raws.first().start, "", emptyList(), isInterlude = true)
        }
        for (i in raws.indices) {
            val r = raws[i]
            val nextStart = raws.getOrNull(i + 1)?.start ?: end
            if (r.text.isEmpty()) continue // blank lines only mark pauses
            val line = buildLine(r, nextStart).copy(translation = translations[i])
            out += line
            if (nextStart - line.endMs >= INTERLUDE_MIN_MS && i + 1 < raws.size) {
                val nextReal = raws.drop(i + 1).firstOrNull { it.text.isNotEmpty() }?.start ?: continue
                out += LyricLine(line.endMs + 400, nextReal, "", emptyList(), isInterlude = true)
            }
        }
        if (out.none { !it.isInterlude }) return null
        return Lyrics(out, synced = true)
    }

    private fun parseWordTags(body: String): List<Pair<Long, String>>? {
        val matches = wordTag.findAll(body).toList()
        if (matches.isEmpty()) return null
        val result = ArrayList<Pair<Long, String>>()
        for ((idx, m) in matches.withIndex()) {
            val textEnd = matches.getOrNull(idx + 1)?.range?.first ?: body.length
            val chunk = body.substring(m.range.last + 1, textEnd)
            result += toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3]) to chunk
        }
        return result
    }

    private fun buildLine(r: Raw, nextStart: Long): LyricLine {
        val tagged = r.wordTimes?.filter { it.second.isNotEmpty() }
        if (!tagged.isNullOrEmpty()) {
            // Enhanced LRC: real per-word timing. A trailing empty tag gives the end of the last word.
            val trailing = r.wordTimes.lastOrNull()?.takeIf { it.second.isBlank() }?.first
            val words = tagged.mapIndexed { i, (start, t) ->
                val wEnd = tagged.getOrNull(i + 1)?.first ?: trailing ?: minOf(nextStart, start + 900)
                LyricWord(t.replace(Regex("\\s+"), " "), start, wEnd.coerceAtLeast(start + 60))
            }
            val cleaned = words.mapIndexed { i, w -> if (i == words.lastIndex) w.copy(text = w.text.trimEnd()) else w }
            return LyricLine(r.start, cleaned.last().endMs, cleaned.joinToString("") { it.text }.trim(), cleaned)
        }

        // Line-level timing only: estimate a natural singing pace and spread words by length.
        val pieces = splitWords(r.text)
        val available = (nextStart - r.start).coerceAtLeast(300)
        val natural = pieces.size * 380L + 700L
        val sing = minOf(available - 150, natural).coerceAtLeast(minOf(available, 500))
        val weights = pieces.map { it.trim().length + 2.0 }
        val total = weights.sum()
        var t = r.start.toDouble()
        val words = pieces.mapIndexed { i, p ->
            val d = sing * weights[i] / total
            val w = LyricWord(p, t.toLong(), (t + d).toLong())
            t += d
            w
        }
        return LyricLine(r.start, r.start + sing, r.text, words)
    }

    /** Splits into words keeping trailing spaces; scripts without spaces are split per character. */
    private fun splitWords(text: String): List<String> {
        if (!text.contains(' ') && text.length > 4 && text.any { Character.isIdeographic(it.code) || it.code in 0x3040..0x30FF || it.code in 0xAC00..0xD7AF }) {
            return text.map { it.toString() }
        }
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (ch in text) {
            if (ch == ' ') { sb.append(ch); continue }
            if (sb.isNotEmpty() && sb.last() == ' ') { out += sb.toString(); sb.clear() }
            sb.append(ch)
        }
        if (sb.isNotEmpty()) out += sb.toString()
        return out
    }
}
