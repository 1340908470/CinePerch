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
                                   val edgeInset: Float = 0f, val planarOnly: Boolean = false,
                                   val arcWidth: Float = 0f, val arcHeight: Float = 0f,
                                   private val pillar: Float = 0f, private val letterbox: Float = 0f) {
    // The middle of the picture is at the host plane. The two rims are closer
    // to the viewer by this much, irrespective of how many flat layers we draw.
    val rise = screenDepth(arcWidth,arc)
    val halfChord = (arcWidth * .5f - edgeInset).coerceAtLeast(0f)

    fun depthAt(x: Float): Float {
        if (arc <= 0 || halfChord == 0f) return 0f
        if (abs(x) >= halfChord) return rise
        val radius = arcWidth / Math.toRadians(arc.toDouble())
        return (x*x / (radius + sqrt(radius*radius - x*x))).toFloat()
    }

    // Keep the bar near the middle of the window. Its native tooltips can
    // extend past the outer buttons. Menus can span the full picture width.
    fun barDepth(barWidth: Int): Float = 24f + depthAt(barWidth * .5f + 160f)
    val menuDepth = rise + 76f
    // A menu from the lower row must still clear the top of the entire bar.
    // Project the bar's upper edge onto the closer plane before applying the gap.
    fun menuOffsetY(layout: PlayerSize, barWidth: Int): Float {
        val barZ = barDepth(barWidth)
        val top = layout.windowHeight * .5f + layout.barOffset
        val lift = top * (menuDepth - barZ) / (VIEW_DISTANCE_DP - barZ)
        return layout.barOffset - lift.coerceAtLeast(0f) - 12f
    }
    fun inFront(clearance: Float) = rise + clearance

    // A layer at the rim is magnified relative to the middle of the picture.
    // Project inward at a conservative viewing distance in window coordinates.
    // X is limited by the two forward rims, Y by the more distant centre.
    // Leave a small margin for off-axis viewing and the host's lower footer.
    fun insetX(clearance: Float) =
        pillar + edgeInset + halfChord * clearance / (VIEW_DISTANCE_DP - rise) + min(6f,halfChord*.05f)
    fun insetY(clearance: Float) =
        letterbox + arcHeight * .6f * inFront(clearance) / VIEW_DISTANCE_DP + min(8f,arcHeight*.05f)

    fun effective(unavailable: Boolean) = if (unavailable && arc > 0)
        copy(arc = 0,side = SidePose(0f),edgeInset = 0f,planarOnly = true) else this
}

private const val VIEW_DISTANCE_DP = 1200f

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
        return ScreenGeometry(mode,0,SidePose(angle.toFloat()),planarOnly = planarOnly,
            arcWidth = size.width.toFloat(),arcHeight = size.height.toFloat())
    }
    val rect = videoRect(source,size.aspect,fit)
    val width = size.width * rect.width
    val height = size.height * rect.height
    val arc = screenArc(mode,width * gain,planarOnly)
    if (arc == 0 || width <= 0f) return ScreenGeometry(mode,0,SidePose(0f),planarOnly = planarOnly,
        arcWidth = width,arcHeight = height,pillar = (size.width-width)/2,letterbox = (size.height-height)/2)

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
    return ScreenGeometry(mode,arc,pose,(width/2 - radius * sin(edge)).toFloat(),arcWidth = width,
        arcHeight = height,pillar = (size.width-width)/2,letterbox = (size.height-height)/2)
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
