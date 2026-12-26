package com.rfwalker.core.export

/**
 * A stored SSID as export text (F21-1: hidden networks can be stored as NUL characters, which break Excel).
 * [escaped] can look the same for two different names (a real backslash is kept as it is); [hex] tells them apart.
 */
object SsidText {
    /** Control characters (U+0000..U+001F, U+007F) written as `\xNN`, everything else unchanged. */
    fun escaped(ssid: String?): String? = ssid?.let { s ->
        buildString {
            s.forEach { c -> if (c < ' ' || c == '\u007F') append("\\x").append("%02X".format(c.code)) else append(c) }
        }
    }

    /** UTF-8 bytes of the stored name in upper-case hex. */
    fun hex(ssid: String?): String? = ssid?.toByteArray(Charsets.UTF_8)?.joinToString("") { "%02X".format(it) }
}
