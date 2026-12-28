package il.nekudot.core

class Concept(
    val id: String, val cats: List<String>, val subs: List<String>, val trigKeys: List<List<String>>,
    val expWords: List<String>, val sug: String?, val order: Int
)

/** query-understanding knowledge, parsed from assets/thesaurus.txt (same file the pipeline reads). */
class Thesaurus(
    val stop: Set<String>, val near: Set<String>,
    /** alias phrase tokens -> canonical city name */
    val aliases: List<Pair<List<String>, String>>, val concepts: List<Concept>
) {
    companion object {
        /** "אנגלית" must not be cut to "אנגל", which is a different word (and a bakery). The full word still matches itself. */
        private fun triggerKey(t: String) = if (t.length >= 5 && t.endsWith("ית")) t else Text.stemKey(t)

        fun parse(text: String): Thesaurus {
            val stop = HashSet<String>()
            val near = HashSet<String>()
            val aliases = ArrayList<Pair<List<String>, String>>()
            val concepts = ArrayList<Concept>()
            var mode = ""
            var cid = ""
            var cats = emptyList<String>()
            var subs = emptyList<String>()
            var trig = emptyList<String>()
            var exp = emptyList<String>()
            var sug: String? = null
            fun flush() {
                if (cid.isEmpty()) return
                val keys = trig.map { ph -> Text.tokens(Text.normalize(ph)).map { triggerKey(it) } }.filter { it.isNotEmpty() }
                val words = LinkedHashSet<String>()
                for (w in exp) { val n = Text.normalize(w); if (n.isNotEmpty() && ' ' !in n) words.add(n) }
                for (ph in trig) { val n = Text.normalize(ph); if (n.isNotEmpty() && ' ' !in n) words.add(n) }
                concepts.add(Concept(cid, cats, subs, keys, words.toList(), sug, concepts.size))
                cid = ""
            }
            for (line0 in text.lines()) {
                val line = line0.trimEnd()
                if (line.isBlank() || line.trimStart().startsWith("#")) continue
                if (line.startsWith("@")) {
                    flush()
                    val parts = line.substring(1).trim().split(Regex("\\s+"), 2)
                    mode = parts[0]
                    if (mode == "concept") {
                        cid = parts.getOrElse(1) { "" }.trim()
                        cats = emptyList(); subs = emptyList(); trig = emptyList(); exp = emptyList(); sug = null
                    }
                    continue
                }
                when (mode) {
                    "stop" -> line.split(Regex("\\s+")).forEach { val n = Text.normalize(it); if (n.isNotEmpty()) stop.add(n) }
                    "near" -> line.split(Regex("\\s+")).forEach { val n = Text.normalize(it); if (n.isNotEmpty()) near.add(n) }
                    "alias" -> {
                        val i = line.indexOf('=')
                        if (i > 0) {
                            val a = Text.tokens(Text.normalize(line.substring(0, i)))
                            val b = line.substring(i + 1).trim()
                            if (a.isNotEmpty() && b.isNotEmpty()) aliases.add(Pair(a, b))
                        }
                    }
                    "concept" -> {
                        val i = line.indexOf(':')
                        if (i > 0) {
                            val k = line.substring(0, i).trim()
                            val v = line.substring(i + 1).trim()
                            when (k) {
                                "cat" -> cats = v.split('|').map { it.trim() }.filter { it.isNotEmpty() }
                                "sub" -> subs = v.split('|').map { it.trim() }.filter { it.isNotEmpty() }
                                "trig" -> trig = v.split('|').map { it.trim() }.filter { it.isNotEmpty() }
                                "exp" -> exp = v.split(Regex("\\s+")).filter { it.isNotEmpty() }
                                "sug" -> sug = v
                            }
                        }
                    }
                }
            }
            flush()
            return Thesaurus(stop, near, aliases, concepts)
        }
    }
}
