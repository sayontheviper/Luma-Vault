package com.example.camera

/** What the camera appears to be looking at, and the tuning given to a photo of it. */
enum class Scene(val label: String, val values: EditValues, internal val labels: Set<String>) {
    // Portraits also get the face-aware Natural Light treatment
    PORTRAIT(
        "Portrait",
        EditValues(temperature = 8, vibrance = 5),
        setOf("selfie", "smile", "person", "skin", "eyelash", "beard", "moustache"),
    ),
    DOCUMENT(
        "Document",
        EditValues(contrast = 25, whites = 30, highlights = 15, saturation = -30, sharpening = 45),
        setOf("paper", "newspaper", "receipt", "menu"),
    ),
    FOOD(
        "Food",
        EditValues(temperature = 12, vibrance = 20, texture = 15, contrast = 6),
        setOf(
            "food", "meal", "cuisine", "fast food", "pizza", "hot dog", "cheeseburger", "bento", "pie",
            "sushi", "cake", "bread", "fruit", "vegetable", "dessert", "lunch", "supper",
        ),
    ),
    LANDSCAPE(
        "Landscape",
        EditValues(
            dehaze = 18, clarity = 12, vibrance = 18, highlights = -12,
            // Greens, aquas and blues a little deeper
            mixer = MixColor.entries.map {
                if (it == MixColor.GREEN || it == MixColor.AQUA || it == MixColor.BLUE) Shift(saturation = 15) else Shift()
            },
        ),
        setOf("sky", "mountain", "beach", "sunset", "river", "lake", "canyon", "forest", "iceberg", "waterfall"),
    ),
    // Judged by brightness rather than by what is in it, and shot as a merged burst
    NIGHT("Night", EditValues(shadows = 8, highlights = -10, blacks = -12, contrast = 10, vibrance = 8, sharpening = 20), emptySet()),
}

object SceneRules {
    /** Average brightness, 0 to 255, below which a scene counts as night. */
    const val DARK = 55f
    private const val SURE = 0.6f

    /**
     * The scene for a sample with these [seen] labels and confidences. When several fit, the
     * earlier one in [Scene] wins, so a person against the sky is a portrait.
     */
    fun classify(seen: List<Pair<String, Float>>, brightness: Float): Scene? {
        if (brightness < DARK) return Scene.NIGHT
        val sure = seen.filter { it.second >= SURE }.map { it.first.lowercase() }
        return Scene.entries.firstOrNull { scene -> sure.any { it in scene.labels } }
    }
}
