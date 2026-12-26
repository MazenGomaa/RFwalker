package com.rfwalker.core.format

/**
 * Minimal JSON writer for the small `extraJson` / `detailJson` / `rawJson` columns (no library in `:core`).
 * Values: String, Number, Boolean, null, Map<String, Any?>, List<Any?>. Strings are escaped per RFC 8259; doubles use
 * Kotlin's `toString()`; NaN and infinite numbers become null. Anything else is written as its `toString()` text.
 */
object JsonText {
    fun obj(vararg pairs: Pair<String, Any?>): String = StringBuilder().also { writeMap(it, pairs.asList()) }.toString()

    fun value(v: Any?): String = StringBuilder().also { write(it, v) }.toString()

    private fun writeMap(sb: StringBuilder, entries: List<Pair<String, Any?>>) {
        sb.append('{')
        entries.forEachIndexed { i, (k, v) ->
            if (i > 0) sb.append(',')
            writeString(sb, k); sb.append(':'); write(sb, v)
        }
        sb.append('}')
    }

    private fun write(sb: StringBuilder, v: Any?) {
        when (v) {
            null -> sb.append("null")
            is String -> writeString(sb, v)
            is Boolean -> sb.append(v)
            is Double -> if (v.isFinite()) sb.append(v) else sb.append("null")
            is Float -> if (v.isFinite()) sb.append(v) else sb.append("null")
            is Number -> sb.append(v)
            is Map<*, *> -> writeMap(sb, v.entries.map { it.key.toString() to it.value })
            is Iterable<*> -> {
                sb.append('[')
                v.forEachIndexed { i, e -> if (i > 0) sb.append(','); write(sb, e) }
                sb.append(']')
            }
            else -> writeString(sb, v.toString())
        }
    }

    /**
     * Reads back a JSON object written by [obj]. Numbers come back as Double, objects as `Map<String, Any?>` (key order
     * kept), arrays as `List<Any?>`. Returns null for anything that is not one complete, valid object.
     */
    fun parseObject(text: String): Map<String, Any?>? = runCatching {
        val p = Parser(text)
        p.skipWs()
        if (p.peek() != '{') return null
        val v = p.value()
        p.skipWs()
        if (!p.atEnd()) return null
        @Suppress("UNCHECKED_CAST")
        v as Map<String, Any?>
    }.getOrNull()

    private class Parser(private val s: String) {
        private var i = 0
        fun atEnd() = i >= s.length
        fun peek(): Char = if (i < s.length) s[i] else throw IllegalArgumentException("end of text")
        fun skipWs() { while (i < s.length && s[i].isWhitespace()) i++ }
        private fun expect(c: Char) { require(peek() == c) { "expected $c at $i" }; i++ }
        private fun word(w: String, v: Any?): Any? { require(s.startsWith(w, i)) { "bad literal at $i" }; i += w.length; return v }

        fun value(): Any? {
            skipWs()
            return when (val c = peek()) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw IllegalArgumentException("bad value at $i")
            }
        }

        private fun obj(): Map<String, Any?> {
            expect('{')
            val m = LinkedHashMap<String, Any?>()
            skipWs()
            if (peek() == '}') { i++; return m }
            while (true) {
                skipWs()
                val k = str()
                skipWs(); expect(':')
                m[k] = value()
                skipWs()
                if (peek() == ',') { i++; continue }
                expect('}')
                return m
            }
        }

        private fun arr(): List<Any?> {
            expect('[')
            val l = ArrayList<Any?>()
            skipWs()
            if (peek() == ']') { i++; return l }
            while (true) {
                l += value()
                skipWs()
                if (peek() == ',') { i++; continue }
                expect(']')
                return l
            }
        }

        private fun str(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                val c = peek(); i++
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        val e = peek(); i++
                        when (e) {
                            '"', '\\', '/' -> sb.append(e)
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> throw IllegalArgumentException("bad escape at $i")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun num(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(start, i).toDouble()
        }
    }

    private fun writeString(sb: StringBuilder, s: String) {
        sb.append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
        }
        sb.append('"')
    }
}
