package com.alexgu.alexphotos

/**
 * Colour recipes for adjustments and filters, as 4 x 5 colour matrices in the layout Android uses: the first five
 * numbers say how the new red is made from the old red, green, blue, alpha and a constant, and so on for green,
 * blue and alpha. Channels run from 0 to 255. Written without Android classes so they can be tested.
 */
object ColorMath {
    val IDENTITY = floatArrayOf(
        1f, 0f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f, 0f,
        0f, 0f, 1f, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )

    private const val LUMA_RED = 0.213f
    private const val LUMA_GREEN = 0.715f
    private const val LUMA_BLUE = 0.072f
    private const val CHANNEL_MAX = 255f
    private const val MIDDLE_GREY = 127.5f

    /** 1 leaves colours alone, 0 turns the picture grey, 2 doubles how colourful it is. */
    fun saturation(amount: Float): FloatArray {
        val inverse = 1f - amount
        val red = LUMA_RED * inverse
        val green = LUMA_GREEN * inverse
        val blue = LUMA_BLUE * inverse
        return floatArrayOf(
            red + amount, green, blue, 0f, 0f,
            red, green + amount, blue, 0f, 0f,
            red, green, blue + amount, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    /** 1 leaves the picture alone; more pushes light and dark apart around middle grey, less pulls them together. */
    fun contrast(scale: Float): FloatArray {
        val shift = MIDDLE_GREY * (1f - scale)
        return floatArrayOf(
            scale, 0f, 0f, 0f, shift,
            0f, scale, 0f, 0f, shift,
            0f, 0f, scale, 0f, shift,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    /** Adds [offset] (on the 0 to 255 scale) to red, green and blue. */
    fun brightness(offset: Float): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f, offset,
        0f, 1f, 0f, 0f, offset,
        0f, 0f, 1f, 0f, offset,
        0f, 0f, 0f, 1f, 0f,
    )

    /** Multiplies each colour by its own amount, then adds the offsets. */
    private fun tint(red: Float, green: Float, blue: Float, redShift: Float = 0f, greenShift: Float = 0f, blueShift: Float = 0f) =
        floatArrayOf(
            red, 0f, 0f, 0f, redShift,
            0f, green, 0f, 0f, greenShift,
            0f, 0f, blue, 0f, blueShift,
            0f, 0f, 0f, 1f, 0f,
        )

    /** The recipe that does [first] and then [second]. */
    fun then(first: FloatArray, second: FloatArray): FloatArray {
        val result = FloatArray(20)
        for (row in 0 until 4) {
            for (column in 0 until 5) {
                var sum = 0f
                for (k in 0 until 4) sum += second[row * 5 + k] * first[k * 5 + column]
                if (column == 4) sum += second[row * 5 + 4]
                result[row * 5 + column] = sum
            }
        }
        return result
    }

    /** What a colour (each channel 0 to 255) becomes, kept within 0 to 255. */
    fun apply(matrix: FloatArray, red: Float, green: Float, blue: Float): Triple<Float, Float, Float> {
        fun channel(row: Int) =
            (matrix[row * 5] * red + matrix[row * 5 + 1] * green + matrix[row * 5 + 2] * blue + matrix[row * 5 + 3] * CHANNEL_MAX + matrix[row * 5 + 4])
                .coerceIn(0f, CHANNEL_MAX)
        return Triple(channel(0), channel(1), channel(2))
    }

    fun forFilter(filter: PhotoFilter): FloatArray = when (filter) {
        PhotoFilter.NONE -> IDENTITY
        PhotoFilter.VIVID -> then(saturation(1.35f), contrast(1.12f))
        PhotoFilter.WARM -> tint(1.08f, 1.0f, 0.9f, redShift = 6f, blueShift = -6f)
        PhotoFilter.COOL -> tint(0.92f, 1.0f, 1.08f, redShift = -6f, blueShift = 6f)
        PhotoFilter.MONO -> saturation(0f)
        PhotoFilter.SEPIA -> floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 0f,
            0.349f, 0.686f, 0.168f, 0f, 0f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
        PhotoFilter.FADE -> then(saturation(0.85f), then(contrast(0.85f), brightness(10f)))
    }

    /** The whole recipe for the Adjust sliders followed by the chosen filter. */
    fun forEdit(adjustments: Adjustments, filter: PhotoFilter): FloatArray {
        var recipe = IDENTITY
        if (adjustments.saturation != 0f) recipe = then(recipe, saturation(1f + adjustments.saturation))
        if (adjustments.contrast != 0f) recipe = then(recipe, contrast(1f + adjustments.contrast * CONTRAST_RANGE))
        if (adjustments.brightness != 0f) recipe = then(recipe, brightness(adjustments.brightness * BRIGHTNESS_RANGE))
        if (filter != PhotoFilter.NONE) recipe = then(recipe, forFilter(filter))
        return recipe
    }

    private const val CONTRAST_RANGE = 0.5f
    private const val BRIGHTNESS_RANGE = 64f
}
