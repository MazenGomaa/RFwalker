package com.rfwalker.core.format

/** Count plus noun, singular only for exactly 1: "1 session", "0 sessions", "2 entries" (with [many] given). */
object Plural {
    fun of(n: Int, one: String, many: String = one + "s"): String = of(n.toLong(), one, many)

    fun of(n: Long, one: String, many: String = one + "s"): String = "$n ${if (n == 1L) one else many}"
}
