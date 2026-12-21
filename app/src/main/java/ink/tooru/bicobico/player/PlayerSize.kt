package ink.tooru.bicobico.player

import kotlin.math.roundToInt

internal enum class PictureRatio(val label: String, private val ratio: Float? = null) {
    AUTO("自动"), WIDE("16:9",16f/9), CLASSIC("4:3",4f/3), CINEMA("21:9",21f/9),
    SQUARE("1:1",1f), VERTICAL("9:16",9f/16);

    fun resolve(source: Float) = ratio ?: source.takeIf { it.isFinite() && it > 0 } ?: (16f/9)
}

internal enum class PlayerHeightProfile(val key: String, val defaultHeight: Int) {
    LANDSCAPE("windowPictureHeight",PlayerSize.DEFAULT),
    PORTRAIT("portraitPictureHeight",768),
    FEED("feedPictureHeight",720);

    companion object {
        private const val LEGACY_LANDSCAPE_DEFAULT = 560

        fun select(aspect: Float, feed: Boolean) = when {
            feed -> FEED
            aspect < 1f -> PORTRAIT
            else -> LANDSCAPE
        }

        fun restore(profile: PlayerHeightProfile, saved: Int?): Int {
            val value = saved ?: profile.defaultHeight
            return if (profile == LANDSCAPE && value == LEGACY_LANDSCAPE_DEFAULT) {
                profile.defaultHeight
            } else value
        }
    }
}

/** PICO scales the full window, including its transparent toolbar clearance. */
internal data class PlayerSize(val height: Int, val width: Int) {
    val windowWidth get() = width.coerceAtLeast(320)
    val windowHeight get() = (height / (1f - TOOLBAR_FRACTION)).roundToInt()
    fun matchesWindow(widthDp: Float, heightDp: Float) =
        kotlin.math.abs(widthDp - windowWidth) <= 3f && kotlin.math.abs(heightDp - windowHeight) <= 2f

    // A portrait toolbar can extend under the side panels without widening the video.
    fun controlsFor(portrait: Boolean) = if (portrait) copy(width = width.coerceAtLeast(812)) else this

    // The quality button starts at the left edge of the centered multi-row bar.
    fun stackedMenuInset(barWidth: Int) = (barWidth - windowWidth).coerceAtLeast(0) / 2f

    // The native single-row toolbar is centered on the bottom edge of the container.
    fun barBottom(barHeight: Int, belowPicture: Boolean) =
        if (belowPicture) height + BAR_GAP + barHeight else windowHeight + barHeight / 2

    fun sideHeight(barWidth: Int, barHeight: Int, belowPicture: Boolean): Int =
        if (barWidth > windowWidth || barHeight <= 0) height else barBottom(barHeight,belowPicture)

    val showSkips get() = windowWidth >= 572
    val showExtras get() = windowWidth >= 764
    val showTimeline get() = timelineWidth >= 142
    val timelineWidth get(): Int {
        val buttons = 5 + (if (showSkips) 2 else 0) + (if (showExtras) 4 else 0)
        // Below 190 dp the timeline omits total time to preserve the seek target.
        // Reserve the native toolbar's side insets before allocating the seek track.
        return (windowWidth - 94 - buttons * 48).coerceIn(0,370)
    }

    companion object {
        const val BAR_GAP = 8
        const val DEFAULT = 520
        const val TOOLBAR_FRACTION = 64f / 568f
        const val MIN = 360
        const val MAX = 1512
        fun pictureHeight(windowHeight: Int) = (windowHeight * (1f - TOOLBAR_FRACTION)).roundToInt()

        fun fit(requestedHeight: Int, aspect: Float): PlayerSize {
            val ratio = aspect.takeIf { it.isFinite() && it > 0 } ?: (16f / 9f)
            val height = requestedHeight.coerceIn(MIN, MAX).coerceAtMost((2700f / ratio).toInt().coerceAtLeast(1))
            return PlayerSize(height, (height * ratio).roundToInt().coerceAtLeast(1))
        }
    }
}
