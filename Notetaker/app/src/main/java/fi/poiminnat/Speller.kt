package fi.poiminnat

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import java.util.Locale

/**
 * Cleans up recognized text with the phone's own spell checker (the keyboard's dictionary):
 * joins words split across line ends and fixes words that look misspelled.
 * Works without a spell checker too; then only hyphenated line breaks are joined.
 */
class Speller(private val ctx: Context) {
    private class Res(val typo: Boolean, val sug: List<String>)

    private val hyphens = setOf('-', '‐', '‑', '¬', '­', '–')

    /** A zero between letters is almost always a misread "o" (e.g. "ro0-malaisten"). */
    private fun zeroToO(t: String): String {
        if (t.none { it == '0' } || t.count { it.isLetter() } < 2) return t
        val c = t.toCharArray()
        for (i in c.indices) if (c[i] == '0' && ((i > 0 && c[i - 1].isLetter()) || (i + 1 < c.size && c[i + 1].isLetter()))) c[i] = 'o'
        return String(c)
    }

    fun fix(lines: List<String>, done: (String) -> Unit) {
        val rows = lines.map { l -> tokens(l).map { zeroToO(it) } }.filter { it.isNotEmpty() }
        if (rows.isEmpty()) { done(""); return }
        val text = lines.joinToString(" ")
        val queries = mutableSetOf<String>()
        rows.forEach { r -> r.forEach { core(it).let { c -> if (isWord(c)) queries.add(c) } } }
        for (i in 0 until rows.size - 1) {
            val p = core(rows[i].last()); val n = core(rows[i + 1].first())
            if (isWord(p) && isWord(n)) { queries.add(p + n); queries.add("$p-$n") }
        }
        val fiFirst = text.any { it in "äöåÄÖÅ" }
        val locales = if (fiFirst) listOf(Locale("fi", "FI"), Locale("en", "US")) else listOf(Locale("en", "US"), Locale("fi", "FI"))
        check(queries.toList(), locales) { res -> done(joinHyphens(build(rows, res))) }
    }

    /** Every word ending in a hyphen is glued to the next word, hyphen removed ("tunge- taan" -> "tungetaan"). */
    fun joinHyphens(text: String): String =
        text.replace(Regex("(\\p{L})[-\u2010\u2011\u00AC\u00AD\u2013]\\s+(\\p{L})"), "$1$2")

    private fun tokens(line: String): List<String> {
        val out = mutableListOf<String>()
        line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { tk ->
            // A lone hyphen belongs to the word before it.
            if (tk.all { it in hyphens } && out.isNotEmpty()) out[out.size - 1] = out.last() + "-" else out.add(tk)
        }
        return out
    }

    private fun lead(s: String) = s.takeWhile { !it.isLetterOrDigit() }
    private fun trail(s: String) = s.takeLastWhile { !it.isLetterOrDigit() }
    private fun core(s: String): String {
        val l = lead(s).length; val t = trail(s).length
        return if (l + t >= s.length) "" else s.substring(l, s.length - t)
    }
    private fun isWord(s: String) = s.length >= 2 && s.all { it.isLetter() || it == '-' || it == '\'' }
    private fun endsHyphen(s: String) = s.isNotEmpty() && s.last() in hyphens && s.length > 1 && s[s.length - 2].isLetter()

    private fun build(rows: List<List<String>>, res: Map<String, Res>): String {
        fun valid(w: String) = res[w]?.typo == false
        fun known(w: String) = res.containsKey(w)
        val words = mutableListOf<String>()
        rows.forEachIndexed { i, row ->
            val cur = row.toMutableList()
            if (i > 0 && words.isNotEmpty()) {
                val prev = words.last(); val next = cur.first()
                val p = core(prev); val n = core(next)
                val joined: String? = when {
                    endsHyphen(prev) && n.isNotEmpty() && n.first().isLetter() -> {
                        val pc = p.trimEnd { it in hyphens }
                        // Keep a real compound hyphen (e.g. "EU-maa"), drop a line-break hyphen.
                        if (known(pc + n) && !valid(pc + n) && valid("$pc-$n")) "$pc-$n"
                        else if (n.first().isUpperCase() && !valid(pc + n)) "$pc-$n"
                        else pc + n
                    }
                    isWord(p) && isWord(n) && n.first().isLowerCase() && valid(p + n) && (!valid(p) || !valid(n)) -> p + n
                    else -> null
                }
                if (joined != null) {
                    words[words.size - 1] = lead(prev) + joined + trail(next)
                    cur.removeAt(0)
                }
            }
            words.addAll(cur)
        }
        return words.joinToString(" ") { correct(it, res) }
    }

    private fun correct(token: String, res: Map<String, Res>): String {
        val c = core(token)
        if (c.length < 4 || !c.all { it.isLetter() } || c.all { it.isUpperCase() }) return token
        val r = res[c] ?: return token
        if (!r.typo) return token
        val best = r.sug.firstOrNull { s ->
            s.isNotBlank() && !s.contains(' ') &&
                dist(s.lowercase(), c.lowercase()) <= (if (c.length < 6) 1 else 2)
        } ?: return token
        val fixed = if (c.first().isUpperCase()) best.replaceFirstChar { it.uppercase() } else best
        return lead(token) + fixed + trail(token)
    }

    private fun dist(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]; d[0] = i
            for (j in 1..b.length) {
                val tmp = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return d[b.length]
    }

    /** Asks each locale's spell checker about every word; a word is fine if any locale knows it. */
    private fun check(words: List<String>, locales: List<Locale>, done: (Map<String, Res>) -> Unit) {
        val tsm = ctx.getSystemService(Context.TEXT_SERVICES_MANAGER_SERVICE) as? TextServicesManager
        val main = Handler(Looper.getMainLooper())
        val merged = mutableMapOf<String, Res>()
        var finished = false
        fun finish() { if (!finished) { finished = true; done(merged) } }
        main.postDelayed({ finish() }, 6000)
        if (tsm == null || words.isEmpty()) { finish(); return }

        fun runLocale(li: Int) {
            if (finished) return
            if (li >= locales.size) { finish(); return }
            val chunks = words.chunked(20)
            var ci = 0
            var session: SpellCheckerSession? = null
            fun send() {
                if (finished) return
                if (ci >= chunks.size) { session?.close(); runLocale(li + 1); return }
                session?.getSentenceSuggestions(chunks[ci].mapIndexed { k, w -> TextInfo(w, k, k) }.toTypedArray(), 5)
            }
            val listener = object : SpellCheckerSession.SpellCheckerSessionListener {
                override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) {}
                override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) {
                    val chunk = chunks[ci]
                    results?.forEachIndexed { k, r ->
                        val w = chunk.getOrNull(k) ?: return@forEachIndexed
                        val (typo, sug) = if (r == null || r.suggestionsCount == 0) false to emptyList()
                        else {
                            val si = r.getSuggestionsInfoAt(0)
                            val t = si.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO != 0
                            t to (0 until maxOf(0, si.suggestionsCount)).map { si.getSuggestionAt(it) }
                        }
                        val old = merged[w]
                        merged[w] = when {
                            old == null -> Res(typo, sug)
                            !typo -> Res(false, emptyList())
                            else -> Res(old.typo, if (old.sug.isEmpty()) sug else old.sug)
                        }
                    }
                    ci++
                    main.post { send() }
                }
            }
            session = try { tsm.newSpellCheckerSession(null, locales[li], listener, false) } catch (e: Exception) { null }
            if (session == null) runLocale(li + 1) else send()
        }
        runLocale(0)
    }
}
