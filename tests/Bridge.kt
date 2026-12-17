import il.nekudot.core.*
import java.io.*

class BridgeSql(dbPath: String) : SqlSource {
    private val proc = ProcessBuilder(if (File.separatorChar == 92.toChar()) "python" else "python3", "-B", "-X", "utf8", "tests/sqlbridge.py", dbPath).redirectError(ProcessBuilder.Redirect.INHERIT).start()
    private val out = BufferedWriter(OutputStreamWriter(proc.outputStream, Charsets.UTF_8))
    private val inp = BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8))
    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")
    private fun unesc(s: String): String {
        val sb = StringBuilder(); var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) { sb.append(when (s[i + 1]) { 't' -> '\t'; 'n' -> '\n'; else -> s[i + 1] }); i += 2 } else { sb.append(s[i]); i++ }
        }
        return sb.toString()
    }
    var queries = 0
    override fun query(sql: String, args: Array<String>): List<Array<String?>> {
        queries++
        out.write((listOf(sql) + args.toList()).joinToString("\t") { esc(it) } + "\n"); out.flush()
        val rows = ArrayList<Array<String?>>()
        while (true) {
            val line = inp.readLine() ?: throw IllegalStateException("bridge closed")
            if (line == "\\E") break
            if (line.startsWith("\\X")) { val msg = line.substring(2); while (inp.readLine() != "\\E") {}; throw RuntimeException("SQL error: $msg\n$sql") }
            rows.add(line.split('\t').map { if (it == "\\N") null else unesc(it) }.toTypedArray())
        }
        return rows
    }
    fun close() { proc.destroy() }
}

