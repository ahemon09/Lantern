package dev.lantern.core

/** Small strict JSON reader, so `core` has no dependencies. Yields Map, List, String, Double, Boolean or null. */
object Json {
    private const val MAX_DEPTH = 32

    fun parse(text: String): Any? {
        val reader = Reader(text.removePrefix("\uFEFF"))
        val value = reader.value(0)
        reader.skipSpace()
        require(reader.atEnd()) { "Unexpected data after JSON" }
        return value
    }

    private class Reader(private val s: String) {
        private var i = 0
        fun atEnd() = i >= s.length
        fun skipSpace() { while (i < s.length && s[i] in " \t\r\n") i++ }
        private fun peek(): Char { require(i < s.length) { "Truncated JSON" }; return s[i] }
        private fun take(c: Char) { require(peek() == c) { "Expected '$c' at $i" }; i++ }

        fun value(depth: Int): Any? {
            require(depth <= MAX_DEPTH) { "JSON nested too deeply" }
            skipSpace()
            return when (peek()) {
                '{' -> obj(depth)
                '[' -> array(depth)
                '"' -> string()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> number()
            }
        }

        private fun obj(depth: Int): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            take('{'); skipSpace()
            if (peek() == '}') { i++; return out }
            while (true) {
                skipSpace()
                val key = string()
                skipSpace(); take(':')
                out[key] = value(depth + 1)
                skipSpace()
                if (peek() == ',') i++ else { take('}'); return out }
            }
        }

        private fun array(depth: Int): List<Any?> {
            val out = ArrayList<Any?>()
            take('['); skipSpace()
            if (peek() == ']') { i++; return out }
            while (true) {
                out.add(value(depth + 1))
                skipSpace()
                if (peek() == ',') i++ else { take(']'); return out }
            }
        }

        private fun string(): String {
            take('"')
            val out = StringBuilder()
            while (true) {
                val c = peek(); i++
                if (c == '"') return out.toString()
                require(c >= ' ') { "Control character in string" }
                if (c != '\\') { out.append(c); continue }
                val e = peek(); i++
                when (e) {
                    '"', '\\', '/' -> out.append(e)
                    'b' -> out.append('\b')
                    'f' -> out.append('\u000C')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    't' -> out.append('\t')
                    'u' -> {
                        require(i + 4 <= s.length) { "Bad unicode escape" }
                        out.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4
                    }
                    else -> throw IllegalArgumentException("Bad escape")
                }
            }
        }

        private fun word(w: String, v: Any?): Any? {
            require(s.startsWith(w, i)) { "Unexpected token at $i" }
            i += w.length
            return v
        }

        private fun number(): Double {
            val start = i
            while (i < s.length && s[i] in "+-0123456789.eE") i++
            return requireNotNull(s.substring(start, i).toDoubleOrNull()) { "Unexpected token at $start" }
        }
    }
}
