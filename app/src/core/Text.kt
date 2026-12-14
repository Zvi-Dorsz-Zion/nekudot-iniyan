package il.nekudot.core

import java.text.Normalizer

/** Hebrew-aware text normalisation. MUST stay identical to pipeline/hebrew_text.py (verified by tests/golden). */
object Text {
    private const val PREFIX_LETTERS = "הובכלמש"
    private val TWO_PREFIXES = arrayOf("וה", "וב", "ול", "ומ", "וכ", "וש", "כש", "לכ", "מה", "בה", "לה", "שה", "כה")

    private fun isNiqqud(cp: Int) =
        cp in 0x0591..0x05BD || cp == 0x05BF || cp == 0x05C1 || cp == 0x05C2 || cp == 0x05C4 || cp == 0x05C5 || cp == 0x05C7

    private fun isDrop(cp: Int) = when (cp) {
        '\''.code, '"'.code, '`'.code, 0xB4, 0x2019, 0x2018, 0x201C, 0x201D, 0x05F3, 0x05F4 -> true
        else -> false
    }

    private fun foldFinal(c: Char): Char = when (c) {
        'ך' -> 'כ'; 'ם' -> 'מ'; 'ן' -> 'נ'; 'ף' -> 'פ'; 'ץ' -> 'צ'; else -> c
    }

    /** NFKC, strip niqqud + quotes, fold final letters, lowercase ASCII, punctuation -> single space. */
    fun normalize(s: String?): String {
        if (s.isNullOrEmpty()) return ""
        val src = Normalizer.normalize(s, Normalizer.Form.NFKC)
        val sb = StringBuilder(src.length)
        var pendingSpace = false
        var i = 0
        while (i < src.length) {
            val cp = src.codePointAt(i)
            i += Character.charCount(cp)
            if (isNiqqud(cp) || isDrop(cp)) continue
            var out = -1
            if (cp == 0x05BE) {
                out = -1
            } else if (cp in 0x05D0..0x05EA) {
                out = foldFinal(cp.toChar()).code
            } else if (cp in 'A'.code..'Z'.code) {
                out = cp + 32
            } else if (Character.isLetterOrDigit(cp)) {
                out = cp
            }
            if (out < 0) {
                pendingSpace = true
            } else {
                if (pendingSpace && sb.isNotEmpty()) sb.append(' ')
                pendingSpace = false
                sb.appendCodePoint(out)
            }
        }
        return sb.toString()
    }

    // FTS4 simple is available on Android 4.4. Keep the Hebrew/ASCII path allocation-free.
    fun ftsKey(text: String): String {
        if (text.all { it.code < 128 || it in 'א'..'ת' }) return text
        return Normalizer.normalize(text.lowercase(java.util.Locale.ROOT), Normalizer.Form.NFD)
            .filterNot { it.code in 0x300..0x36f }
    }

    fun tokens(norm: String): List<String> = if (norm.isEmpty()) emptyList() else norm.split(' ')

    fun hasHebrew(t: String): Boolean {
        for (c in t) if (c in 'א'..'ת') return true
        return false
    }

    fun isDigits(t: String): Boolean = t.isNotEmpty() && t.all { it in '0'..'9' }

    fun stemRaw(t: String): String {
        val n = t.length
        if (n >= 5 && (t.endsWith("ימ") || t.endsWith("ות") || t.endsWith("ית"))) return t.substring(0, n - 2)
        if (n >= 4 && (t.endsWith("ה") || t.endsWith("ת"))) return t.substring(0, n - 1)
        return t
    }

    fun skeleton(t: String): String {
        if (t.length <= 2) return t
        val sb = StringBuilder()
        sb.append(t[0])
        for (i in 1 until t.length) {
            val c = t[i]
            if (c != 'ו' && c != 'י') sb.append(c)
        }
        return if (sb.length >= 2) sb.toString() else t
    }

    /** Forms of a token without a leading preposition / article / conjunction (query side). */
    fun stripPrefixes(t: String): List<String> {
        val res = ArrayList<String>(3)
        val n = t.length
        for (p in TWO_PREFIXES) if (t.startsWith(p) && n - 2 >= 3) res.add(t.substring(2))
        if (n - 1 >= 3 && PREFIX_LETTERS.indexOf(t[0]) >= 0) res.add(t.substring(1))
        return res.distinct()
    }

    fun stemKey(t: String): String = if (hasHebrew(t)) stemRaw(t) else t

    /** Index keys of one normalised token: stem key + 'q'+skeleton key (+ article-stripped variants). */
    fun wordKeys(t: String): List<String> {
        if (!hasHebrew(t)) return listOf(t)
        val forms = ArrayList<String>(3)
        forms.add(t)
        if (t.length >= 5 && (t[0] == 'ה' || t[0] == 'ו')) forms.add(t.substring(1))
        if (t.length >= 6 && t.startsWith("וה")) forms.add(t.substring(2))
        val keys = ArrayList<String>(4)
        for (f in forms) {
            val s = stemRaw(f)
            if (s !in keys) keys.add(s)
            val q = skeleton(s)
            if (q != s && ("q$q") !in keys) keys.add("q$q")
        }
        return keys
    }

    fun indexText(text: String): String {
        val seen = LinkedHashSet<String>()
        for (t in tokens(normalize(text))) for (k in wordKeys(t)) seen.add(k)
        return seen.joinToString(" ")
    }

    fun isSkeletonKey(k: String) = k.length > 1 && k[0] == 'q' && k[1] in 'א'..'ת'
}
