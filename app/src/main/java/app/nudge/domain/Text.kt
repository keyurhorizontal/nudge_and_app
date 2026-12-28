package app.nudge.domain

import java.text.Normalizer

/* ---------- Fuzzy, multi-word search ----------
 * Every query word must match some word (AND). Per word: exact > prefix > substring > typo match
 * (optimal string alignment / Damerau distance: ≤1 for 4–5 letters, ≤2 for 6+). Case, accents and
 * apostrophes are ignored. Extra fields (repeat label, phone digits) count at 60 %. */

fun norm(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
    .replace(Regex("\\p{Mn}+"), "").replace("'", "").replace("’", "")

fun words(s: String): List<String> = norm(s).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

fun osa(a: String, b: String): Int {
    val d = Array(a.length + 1) { IntArray(b.length + 1) }
    for (i in 0..a.length) d[i][0] = i
    for (j in 0..b.length) d[0][j] = j
    for (i in 1..a.length) for (j in 1..b.length) {
        val c = if (a[i - 1] == b[j - 1]) 0 else 1
        d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + c)
        if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
    }
    return d[a.length][b.length]
}

fun tokenScore(t: String, w: String): Double {
    if (w == t) return 3.0
    if (w.startsWith(t)) return 2.5
    if (t.length >= 3 && w.contains(t)) return 1.5
    val k = when { t.length <= 3 -> 0; t.length <= 5 -> 1; else -> 2 }
    if (k == 0) return 0.0
    var dist = osa(t, w)
    if (w.length > t.length) dist = minOf(dist, osa(t, w.substring(0, t.length)))
    return if (dist <= k) 1.2 - dist * 0.3 else 0.0
}

data class Match(val score: Double, val hits: Set<String>)

fun fuzzy(query: String, title: String, extra: String = ""): Match {
    val toks = words(query)
    if (toks.isEmpty()) return Match(1.0, emptySet())
    val tw = words(title); val ew = words(extra)
    val hits = mutableSetOf<String>()
    var total = 0.0
    for (t in toks) {
        var best = 0.0
        for (w in tw) { val v = tokenScore(t, w); if (v > 0) hits += w; if (v > best) best = v }
        for (w in ew) { val v = tokenScore(t, w) * 0.6; if (v > best) best = v }
        if (best == 0.0) return Match(0.0, emptySet())
        total += best
    }
    return Match(total, hits)
}

/* ---------- Phone numbers ---------- */

/** Turns what the user typed into +<country><number>, using the default country code for local numbers. */
fun normalizePhone(raw: String, countryCode: String): String? {
    val t = raw.trim()
    if (t.isEmpty()) return null
    val digits = t.filter { it.isDigit() }
    val cc = countryCode.filter { it.isDigit() }
    val full = when {
        t.startsWith("+") -> digits
        digits.startsWith("00") -> digits.drop(2)
        digits.startsWith("0") -> cc + digits.drop(1)
        digits.length <= 10 && !digits.startsWith(cc) -> cc + digits
        else -> digits
    }
    return if (full.length in 8..15) "+$full" else null
}

/* ---------- WhatsApp message template ---------- */

const val DEFAULT_TEMPLATE = "Hi {name}, quick reminder: {task} on {date} at {time}."
val TEMPLATE_TOKENS = listOf("{name}", "{task}", "{date}", "{time}")

fun fillTemplate(tpl: String, name: String?, task: String, date: String, time: String): String =
    tpl.replace("{name}", name?.trim().orEmpty())
        .replace("{task}", task).replace("{date}", date).replace("{time}", time)
        .replace(Regex("[ \\t]+,"), ",").replace(Regex("[ \\t]{2,}"), " ").trim()
