package com.example.model

/** How often each filter has been used on a photo, so that the usual ones come first. */
object FilterUsage {

    /** Most used first; filters used equally often keep their catalogue order. */
    fun <T> sorted(items: List<T>, usage: Map<String, Int>, id: (T) -> String): List<T> =
        items.sortedByDescending { usage[id(it)] ?: 0 }

    fun used(usage: Map<String, Int>, id: String): Map<String, Int> =
        usage + (id to (usage[id] ?: 0) + 1)

    fun encode(usage: Map<String, Int>): String =
        usage.entries.joinToString(";") { "${it.key}=${it.value}" }

    fun decode(text: String): Map<String, Int> = text.split(';').mapNotNull { entry ->
        val count = entry.substringAfter('=', "").toIntOrNull() ?: return@mapNotNull null
        entry.substringBefore('=') to count
    }.toMap()
}
