package ink.tooru.bicobico.player

import kotlin.math.roundToInt

internal enum class PictureRatio(val label: String, private val ratio: Float? = null) {
    AUTO("跟随视频"), WIDE("16:9",16f/9), CLASSIC("4:3",4f/3), CINEMA("21:9",21f/9),
    SQUARE("1:1",1f), VERTICAL("9:16",9f/16);

    fun resolve(source: Float) = ratio ?: source.takeIf { it.isFinite() && it > 0 } ?: (16f/9)
}

/** Distinguish the initial OS size (including a delayed resize reply) from a user's drag. */
internal class WindowMeasurements(private val requested: PlayerSize) {
    private var previous: PlayerSize? = null
    private var pending = true

    fun matches(size: PlayerSize?) = size != null &&
        requested.matchesWindow(size.width.toFloat(),size.windowHeight.toFloat())

    fun settled(size: PlayerSize?) {
        previous = size
        pending = !matches(size)
    }

    fun isDrag(size: PlayerSize): Boolean {
        val old = previous
        if (old == null || pending && matches(size)) {
            settled(size)
            return false
        }
        // The headset may quantize an already acknowledged 2539 dp host to 2535 dp
        // after tracking settles. Accumulate relative to the last accepted size.
        if (kotlin.math.abs(old.width-size.width) <= maxOf(3,old.width/300) &&
            kotlin.math.abs(old.height-size.height) <= maxOf(2,old.height/300)) return false
        previous = size
        pending = false
        return true
    }
}

/** Video canvas in dp. The side panels and controls never take space from this rectangle. */
internal data class PlayerSize(val height: Int, val width: Int) {
    val aspect get() = width.toFloat() / height
    val windowWidth get() = width.coerceAtLeast(MIN_WIDTH)
    // Extend the host below the canvas so the OS caption doesn't overlap the floating bar.
    val windowHeight get() = hostHeight(height)
    fun homeHeightRange(): IntRange {
        val upper = maxHeight(aspect)
        val lower = maxOf(HOME_MIN_HEIGHT,kotlin.math.ceil(HOME_MIN_WIDTH / aspect).toInt())
        return lower.coerceAtMost(upper)..upper
    }

    fun matchesWindow(widthDp: Float, heightDp: Float) =
        kotlin.math.abs(widthDp - windowWidth) <= 3f && kotlin.math.abs(heightDp - windowHeight) <= 2f

    // A portrait toolbar can extend under the side panels without widening the video.
    fun controlsFor(portrait: Boolean) = if (portrait || width < 360) copy(width = width.coerceAtLeast(812)) else this

    // The quality button starts at the left edge of the centered multi-row bar.
    fun stackedMenuInset(barWidth: Int) = (barWidth - windowWidth).coerceAtLeast(0) / 2f

    val barOffset get() = height + BAR_GAP - windowHeight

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
        // Fallback until Home has been measured. Matches LaunchActivity's default size.
        val HOME = PlayerSize(height = 816, width = 1536)
        const val BAR_GAP = 12
        // The two-row controls stay 104 dp high even on small windows. Leave
        // room for their forward projection above the system's caption icon.
        private const val MIN_FOOTER = BAR_GAP + 104 + 32
        private const val TOOLBAR_FRACTION = 116f / (816f + 116f)
        const val MIN = 360
        const val MAX = 1512
        const val MIN_WIDTH = 320
        const val MAX_WIDTH = 2700
        const val HOME_MIN_WIDTH = 1100
        const val HOME_MIN_HEIGHT = 640
        fun hostHeight(height: Int) = maxOf(height + MIN_FOOTER,(height / (1f - TOOLBAR_FRACTION)).roundToInt())
        fun footer(windowHeight: Float) = maxOf(MIN_FOOTER.toFloat(),windowHeight * TOOLBAR_FRACTION)
        fun pictureHeight(windowHeight: Int) = (windowHeight - footer(windowHeight.toFloat())).roundToInt()

        // The host can be dragged on either axis. Its actual bounds, including any
        // system clamping, determine the canvas and the positions of the side panels.
        fun fromWindow(width: Int, height: Int) = PlayerSize(pictureHeight(height).coerceAtLeast(1),width.coerceAtLeast(1))

        fun fromHome(width: Int, height: Int): PlayerSize {
            if (width <= 0 || height <= 0) return HOME
            return fit(height, width.toFloat() / height)
        }

        fun fit(requestedHeight: Int, aspect: Float): PlayerSize {
            val ratio = aspect.takeIf { it.isFinite() && it > 0 } ?: (16f / 9f)
            val height = requestedHeight.coerceIn(MIN, maxHeight(ratio))
            return PlayerSize(height, (height * ratio).roundToInt().coerceIn(1,MAX_WIDTH))
        }

        fun maxHeight(aspect: Float) = (MAX_WIDTH / aspect).toInt().coerceIn(MIN,MAX)
    }
}
