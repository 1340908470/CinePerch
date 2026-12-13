package ink.tooru.bicobico.content

internal fun timelineRatio(x: Float, down: Float, start: Float, width: Float, radius: Float): Float {
    val track = (width - radius*2).coerceAtLeast(1f)
    val thumb = radius + track*start
    // Keep the user's pinch offset within the thumb, avoiding a jump at drag start.
    return (if (kotlin.math.abs(down-thumb) <= radius) start+(x-down)/track
        else (x-radius)/track).coerceIn(0f,1f)
}
