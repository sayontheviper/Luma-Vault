package com.example.model

/**
 * Filter library built from the Lightroom preset packs (see [PresetData]), one category per pack.
 * [DEFAULT_FILTER] is the unfiltered "None" option and is offered in every category.
 */
object FilterCatalog {

    private fun identity(): FloatArray = FloatArray(20).also {
        it[0] = 1f; it[6] = 1f; it[12] = 1f; it[18] = 1f
    }

    val DEFAULT_FILTER = CameraFilter(
        id = "none",
        name = "None",
        category = FilterCategory.CAMERA,
        colorMatrix = identity(),
        swatchStartHex = 0xFF3A3A44,
        swatchEndHex = 0xFF1F1F26,
    )

    val ALL_FILTERS: List<CameraFilter> by lazy { PresetData.all() }

    /** "None" first, then the category's filters, most used first. */
    fun filtersFor(
        category: FilterCategory,
        favorites: Set<String> = emptySet(),
        usage: Map<String, Int> = emptyMap(),
    ): List<CameraFilter> {
        val inCategory = ALL_FILTERS.filter {
            if (category == FilterCategory.FAVORITES) it.id in favorites else it.category == category
        }
        return listOf(DEFAULT_FILTER) + FilterUsage.sorted(inCategory, usage) { it.id }
    }

    /** Linearly interpolates between identity matrix and target filter matrix by [intensity] (0..1). */
    fun blendedMatrix(filter: CameraFilter, intensity: Float): FloatArray {
        val t = intensity.coerceIn(0f, 1f)
        if (t >= 0.999f) return filter.colorMatrix
        val base = identity()
        val result = FloatArray(20)
        for (i in 0 until 20) {
            result[i] = base[i] + (filter.colorMatrix[i] - base[i]) * t
        }
        return result
    }
}
