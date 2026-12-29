package com.example.model

/** What the vault is narrowed down to. Times are in milliseconds; null means "any". */
data class VaultFilter(
    val from: Long? = null,
    val until: Long? = null,
    /** 35mm-equivalent focal length. */
    val focal: Int? = null,
) {
    val active get() = from != null || until != null || focal != null

    fun accepts(takenMillis: Long, takenFocal: Int?): Boolean =
        (from == null || takenMillis >= from) &&
            (until == null || takenMillis < until) &&
            (focal == null || takenFocal == focal)
}
