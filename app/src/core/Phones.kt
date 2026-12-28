package il.nekudot.core

object Phones {
    /** Is the (trimmed) query a phone-number search? >=3 digits, only digits and phone punctuation. */
    fun looksLikePhone(q: String): Boolean {
        val t = q.trim()
        if (t.isEmpty()) return false
        var digits = 0
        for (c in t) {
            if (c in '0'..'9') digits++
            else if (c == ' ' || c == '-' || c == '+' || c == '(' || c == ')' || c == '.' || c == '*') continue
            else return false
        }
        return digits >= 3
    }

    /** national digits for matching (972 / +972 / 00972 -> leading 0), non-digits dropped */
    /** without a plus, 972 is a country code only in a full number: 972-3-1234567, but not in the local number 972-3000 */
    fun canonical(q: String): String {
        val plus = q.trim().startsWith("+")
        var d = q.filter { it in '0'..'9' }
        if (d.startsWith("00972")) d = "0" + d.substring(5).trimStart('0').let { it }
        else if ((plus || d.length >= 11) && d.startsWith("972")) d = "0" + d.substring(3).trimStart('0')
        return d
    }

    fun upperBound(prefix: String): String = prefix + "~"

    /** nice display for a digits-only national number (matches pipeline formatting) */
    fun display(d: String): String = when {
        d.length == 10 && d.startsWith("05") -> d.substring(0, 3) + "-" + d.substring(3)
        d.length == 10 && d.startsWith("07") -> d.substring(0, 3) + "-" + d.substring(3)
        d.length == 9 && d.startsWith("0") -> d.substring(0, 2) + "-" + d.substring(2)
        else -> d
    }
}
