package il.nekudot.core

object Fuzzy {
    /** trigrams of the padded token, identical to pipeline grams() */
    fun grams(t: String): Set<String> {
        val p = "^$t$"
        val out = LinkedHashSet<String>()
        for (i in 0..p.length - 3) out.add(p.substring(i, i + 3))
        return out
    }

    private fun homophones(a: Char, b: Char): Boolean {
        val x = if (a < b) a else b
        val y = if (a < b) b else a
        return (x == 'א' && y == 'ע') || (x == 'ט' && y == 'ת') || (x == 'ח' && y == 'כ') || (x == 'כ' && y == 'ק') ||
            (x == 'ס' && y == 'ש') || (x == 'ב' && y == 'ו')
    }

    private fun isVowelLetter(c: Char) = c == 'ו' || c == 'י'

    /** Weighted Damerau-Levenshtein (optimal string alignment). Homophone substitutions cost .5, ו/י insert/delete .5. */
    fun distance(a: String, b: String): Double {
        val n = a.length
        val m = b.length
        if (n == 0) return m.toDouble()
        if (m == 0) return n.toDouble()
        var prev2 = DoubleArray(m + 1)
        var prev = DoubleArray(m + 1) { it.toDouble() }
        var cur = DoubleArray(m + 1)
        for (i in 1..n) {
            cur[0] = i.toDouble()
            for (j in 1..m) {
                val ca = a[i - 1]
                val cb = b[j - 1]
                val sub = if (ca == cb) 0.0 else if (homophones(ca, cb)) 0.5 else 1.0
                var best = prev[j - 1] + sub
                val del = prev[j] + if (isVowelLetter(ca)) 0.5 else 1.0
                if (del < best) best = del
                val ins = cur[j - 1] + if (isVowelLetter(cb)) 0.5 else 1.0
                if (ins < best) best = ins
                if (i > 1 && j > 1 && ca == b[j - 2] && a[i - 2] == cb) {
                    val tr = prev2[j - 2] + 1.0
                    if (tr < best) best = tr
                }
                cur[j] = best
            }
            val t = prev2; prev2 = prev; prev = cur; cur = t
        }
        return prev[m]
    }

    /** max tolerated distance for a token of the given length */
    fun maxDistance(len: Int): Double = when {
        len <= 3 -> 0.5
        len <= 5 -> 1.0
        len <= 8 -> 1.5
        else -> 2.0
    }
}
