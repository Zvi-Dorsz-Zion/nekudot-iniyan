import il.nekudot.core.Text
import java.io.File

fun main(args: Array<String>) {
    var n = 0
    var bad = 0
    File(args[0]).forEachLine { line ->
        val p = line.split('\t')
        if (p.size < 3) return@forEachLine
        val kn = Text.normalize(p[0])
        val ki = Text.indexText(p[0])
        n++
        if (kn != p[1] || ki != p[2]) {
            bad++
            if (bad <= 12) println("MISMATCH raw=[${p[0]}]\n  py norm=[${p[1]}] idx=[${p[2]}]\n  kt norm=[$kn] idx=[$ki]")
        }
    }
    println("golden: $n lines, $bad mismatches")
}
