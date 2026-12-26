package md.serghei.tripdiary

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import java.util.Locale

/**
 * Interface language. The sources and the database stay in Russian; text is translated when it is
 * shown, by a dictionary keyed with the Russian text (assets/i18n.tsv, built by tools/i18n).
 * What the dictionary does not know stays in Russian.
 */
object Lang {
    /** "" follows the system language. */
    var choice by mutableStateOf("")
        private set
    private var loaded = false

    private class Rule(val key: String, val whole: Regex?, val part: Regex?, val to: Array<String>)
    private var exact: Map<String, Array<String>> = emptyMap()
    /** Longest first: templates with {} and plain phrases. */
    private var rules: List<Rule> = emptyList()
    private val cache = HashMap<String, String>()

    val code: String
        get() = choice.ifEmpty {
            when (Locale.getDefault().language) { "ru" -> "ru"; "ro", "mo" -> "ro"; else -> "en" }
        }
    val locale: Locale get() = Locale.forLanguageTag(code)

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        choice = ctx.getSharedPreferences("lang", Context.MODE_PRIVATE).getString("lang", "") ?: ""
        try {
            val ex = HashMap<String, Array<String>>(); val rl = ArrayList<Rule>()
            ctx.assets.open("i18n.tsv").bufferedReader().forEachLine { line ->
                val p = line.split('\t')
                if (p.size < 3) return@forEachLine
                val key = p[0].replace("\\n", "\n")
                val to = arrayOf(p[1].replace("\\n", "\n"), p[2].replace("\\n", "\n"))
                if ("{}" in key) {
                    val parts = key.split("{}")
                    val whole = Regex(parts.joinToString("(.+?)") { Regex.escape(it) }, RegexOption.DOT_MATCHES_ALL)
                    val sb = StringBuilder()
                    for (i in parts.indices) {
                        sb.append(Regex.escape(parts[i]))
                        if (i < parts.size - 1) {
                            // A placeholder at the edge has nothing to stop it: a word at the start, the rest of the line at the end
                            sb.append(when {
                                i == parts.size - 2 && parts.last().isEmpty() -> "([^\\n]+)"
                                i == 0 && parts[0].isEmpty() -> "(\\S+)"
                                else -> "(.+?)"
                            })
                        }
                    }
                    rl += Rule(key, whole, Regex(sb.toString()), to)
                } else {
                    ex[key] = to
                    if (key.trim().length >= 2 || key.trim() in units) rl += Rule(key, null, null, to)
                }
            }
            exact = ex; rules = rl.sortedByDescending { it.key.length }
        } catch (_: Exception) {
        }
    }

    private val units = setOf("г", "л", "м", "ч")

    fun set(ctx: Context, value: String) {
        choice = value
        ctx.getSharedPreferences("lang", Context.MODE_PRIVATE).edit().putString("lang", value).apply()
    }

    private fun cyr(c: Char) = c in 'а'..'я' || c in 'А'..'Я' || c == 'ё' || c == 'Ё'

    /** Russian text → the chosen language. */
    fun tr(s: String): String {
        val lang = code
        if (lang == "ru" || s.none { cyr(it) }) return s
        val idx = if (lang == "ro") 1 else 0
        val k = "$idx$s"
        synchronized(cache) { cache[k]?.let { return it } }
        val r = translate(s, idx, 0)
        synchronized(cache) { if (cache.size > 3000) cache.clear(); cache[k] = r }
        return r
    }

    /** The text in every language of the app: a file may have been written in another one than is chosen now. */
    fun forms(s: String): List<String> = listOf(s) + exact[s]?.toList().orEmpty()

    private fun fill(to: String, m: MatchResult, idx: Int, depth: Int): String {
        var n = 0
        return holder.replace(to) { translate(m.groupValues.getOrElse(++n) { "" }, idx, depth + 1) }
    }
    private val holder = Regex("\\{\\}")

    private fun translate(s: String, idx: Int, depth: Int): String {
        if (s.none { cyr(it) } || depth > 4) return s
        exact[s]?.let { return it[idx] }
        val t = s.trim()
        if (t.length != s.length) exact[t]?.let { return s.replace(t, it[idx].trim()) }
        for (r in rules) {
            val w = r.whole ?: continue
            if (!s.contains(r.key.substringBefore("{}")) ) continue
            val m = w.matchEntire(s) ?: continue
            return fill(r.to[idx], m, idx, depth)
        }
        // No rule for the whole string: translate the known pieces inside it
        var out = s
        for (r in rules) {
            if (out.none { cyr(it) }) break
            if (r.part != null) {
                val head = r.key.split("{}").maxByOrNull { it.length } ?: ""
                if (head.isNotEmpty() && !out.contains(head)) continue
                out = r.part.replace(out) { m -> if (bounded(out, m.range.first, m.range.last + 1)) fill(r.to[idx], m, idx, depth) else m.value }
            } else {
                var from = 0
                while (true) {
                    val i = out.indexOf(r.key, from)
                    if (i < 0) break
                    val end = i + r.key.length
                    if (bounded(out, i, end)) {
                        out = out.substring(0, i) + r.to[idx] + out.substring(end)
                        from = i + r.to[idx].length
                    } else from = end
                }
            }
        }
        return out
    }

    /** The match does not cut a Russian word in two. */
    private fun bounded(s: String, start: Int, end: Int): Boolean {
        val before = start > 0 && cyr(s[start - 1]) && cyr(s[start])
        val after = end < s.length && cyr(s[end]) && cyr(s[end - 1])
        return !before && !after
    }
}

/** Every text of the app goes through the dictionary: this shadows material3's Text in the package. */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    style: TextStyle = LocalTextStyle.current,
) = androidx.compose.material3.Text(
    text = Lang.tr(text), modifier = modifier, color = color, fontSize = fontSize, fontStyle = fontStyle,
    fontWeight = fontWeight, fontFamily = fontFamily, letterSpacing = letterSpacing, textDecoration = textDecoration,
    textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines,
    minLines = minLines, style = style,
)

/** Language chips: system, Russian, Romanian, English. Names are shown as they are, untranslated. */
@Composable
fun LanguagePicker() {
    val ctx = LocalContext.current
    androidx.compose.material3.Text("🌐 Язык · Limba · Language", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("" to "📱 Auto", "ru" to "Русский", "ro" to "Română", "en" to "English").forEach { (c, name) ->
            FilterChip(selected = Lang.choice == c, onClick = { Lang.set(ctx, c) },
                label = { androidx.compose.material3.Text(name) })
        }
    }
}
