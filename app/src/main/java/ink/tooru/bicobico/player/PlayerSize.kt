package ink.tooru.bicobico.player

import kotlin.math.roundToInt

internal enum class PictureRatio(val label: String, private val ratio: Float? = null) {
    AUTO("自动"), WIDE("16:9",16f/9), CLASSIC("4:3",4f/3), CINEMA("21:9",21f/9),
    SQUARE("1:1",1f), VERTICAL("9:16",9f/16);

    fun resolve(source: Float) = ratio ?: source.takeIf { it.isFinite() && it > 0 } ?: (16f/9)
}

/** PICO scales the full window, including its transparent toolbar clearance. */
internal data class PlayerSize(val height: Int, val width: Int) {
    val windowWidth get() = width.coerceAtLeast(320)
    val windowHeight get() = (height * (568f / DEFAULT)).roundToInt()
    val showSkips get() = windowWidth >= 572
    val showExtras get() = windowWidth >= 716
    val showTimeline get() = timelineWidth >= 190
    val timelineWidth get(): Int {
        val buttons = 4 + (if (showSkips) 2 else 0) + (if (showExtras) 3 else 0)
        // Reserve the native toolbar's side insets before allocating the seek track.
        return (windowWidth - 94 - buttons * 48).coerceIn(0,370)
    }

    companion object {
        const val DEFAULT = 504
        const val MIN = 360
        const val MAX = 1512
        fun pictureHeight(windowHeight: Int) = (windowHeight * (DEFAULT / 568f)).roundToInt()

        fun fit(requestedHeight: Int, aspect: Float): PlayerSize {
            val ratio = aspect.takeIf { it.isFinite() && it > 0 } ?: (16f / 9f)
            val height = requestedHeight.coerceIn(MIN, MAX).coerceAtMost((2700f / ratio).toInt().coerceAtLeast(1))
            return PlayerSize(height, (height * ratio).roundToInt().coerceAtLeast(1))
        }
    }
}
