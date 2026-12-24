package ink.tooru.bicobico.player

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class ScreenLayout(val label: String) {
    FLAT("平面"), CYLINDER("自适应曲面"), WINGS("三屏环抱")
}

internal enum class FocusPlayer(val label: String) {
    INTERNAL("CinePerch"), SYSTEM("PICO 系统播放器")
}

// The visible width, not the host's reserved toolbar or letterbox, subtends the angle.
// Smoothstep keeps both ends stable during small system resize corrections.
private fun expansion(widthDp: Float, from: Float, to: Float): Float {
    if (!widthDp.isFinite()) return 0f
    val x = ((widthDp - from) / (to - from)).coerceIn(0f,1f)
    return x * x * (3f - 2f * x)
}

internal fun screenArc(mode: ScreenLayout, widthDp: Float, planarOnly: Boolean): Int =
    if (mode != ScreenLayout.CYLINDER || planarOnly) 0
    else (56f * expansion(widthDp,1080f,PlayerSize.MAX_WIDTH.toFloat())).roundToInt()

internal fun wingAngle(mode: ScreenLayout, widthDp: Float, manual: Int): Int =
    if (mode == ScreenLayout.WINGS) (30f * expansion(widthDp,900f,2450f)).roundToInt()
    else manual

internal fun screenDepth(width: Float, degrees: Int): Float {
    if (degrees <= 0) return 0f
    val angle = degrees * PI / 180
    return (width / angle * (1 - cos(angle * .5))).toFloat()
}

internal const val PANEL_WIDTH_DP = 360f
internal const val PANEL_GAP_DP = 24f

// The [x] displacement starts at the outer edge of the unbent canvas. Both signs are
// applied by the owning Augment. Depth and tilt are shared by the two inner hinges.
internal data class SidePose(val angle: Float, val x: Float = PANEL_GAP_DP, val z: Float = 0f)
internal data class ScreenGeometry(val mode: ScreenLayout, val arc: Int, val side: SidePose,
                                   val edgeInset: Float = 0f, val planarOnly: Boolean = false)

internal fun spatialScale(physical: Float, reference: Float): Float {
    if (physical <= 0 || reference <= 0) return 1f
    return (physical/reference).takeIf { it.isFinite() && it > 0 } ?: 1f
}

// A push changes the physical size without changing dp. Blend the two widths so the
// system's distance multiplier doesn't immediately saturate the curve on a 100% window.
internal fun screenGeometry(mode: ScreenLayout, size: PlayerSize, source: Float, fit: PictureFit,
                            scale: Float, planarOnly: Boolean, manualTilt: Int): ScreenGeometry {
    val gain = sqrt(scale.takeIf { it.isFinite() && it > 0f } ?: 1f)
    if (mode != ScreenLayout.CYLINDER) {
        val angle = wingAngle(mode,size.width * gain,manualTilt)
        return ScreenGeometry(mode,0,SidePose(angle.toFloat()),planarOnly = planarOnly)
    }
    val width = size.width * videoRect(source,size.aspect,fit).width
    val arc = screenArc(mode,width * gain,planarOnly)
    if (arc == 0 || width <= 0f) return ScreenGeometry(mode,0,SidePose(0f),planarOnly = planarOnly)

    // Continue the same circle beyond the visible video. Each native text panel is a
    // chord, so both its inner and outer edge land on the cylinder. Keep any intentional
    // pillarboxing and keep the gap constant along the arc, even when the chord narrows.
    val radians = arc * PI / 180
    val radius = width / radians
    val edge = radians / 2
    val hinge = edge + PANEL_GAP_DP / radius
    val halfPanel = asin((PANEL_WIDTH_DP / (2 * radius)).coerceIn(0.0,1.0))
    val pose = SidePose(
        angle = Math.toDegrees(hinge + halfPanel).toFloat(),
        x = (radius * sin(hinge) - width/2).toFloat(),
        z = (radius * (1 - cos(hinge))).toFloat()
    )
    return ScreenGeometry(mode,arc,pose,(width/2 - radius * sin(edge)).toFloat())
}

internal data class ScreenVertex(val x: Float, val y: Float, val z: Float, val u: Float, val v: Float)

// Unroll the source onto a circular arc. Its arc length remains the original width.
// Additional strips at the corners keep a small constant physical corner radius.
internal fun cylinderStrip(width: Float, height: Float, degrees: Int, crop: VideoRect): List<ScreenVertex> {
    require(width > 0 && height > 0 && degrees in 1..56)
    val half = width / 2
    val corner = min(.012f,min(half,height / 2) * .5f)
    val flat = half - corner
    val radius = width / (degrees * PI / 180)
    val center = screenDepth(width,degrees) * .5f
    val segments = maxOf(12,degrees)
    return buildList {
        fun pair(s: Float) {
            val a = s / radius
            val x = (sin(a) * radius).toFloat()
            val z = (radius * (1 - cos(a))).toFloat() - center
            val t = (abs(s) - flat).coerceAtLeast(0f)
            val y = height / 2 - corner + sqrt((corner * corner - t * t).coerceAtLeast(0f))
            val u = .5f + s / width * crop.u
            val dv = y / height * crop.v
            add(ScreenVertex(x,y,z,u,.5f+dv))
            add(ScreenVertex(x,-y,z,u,.5f-dv))
        }
        for (i in 0 until 8) pair(-flat - corner * cos(i * PI / 16).toFloat())
        for (i in 0..segments) pair(flat * (2f * i / segments - 1))
        for (i in 7 downTo 0) pair(flat + corner * cos(i * PI / 16).toFloat())
    }
}
