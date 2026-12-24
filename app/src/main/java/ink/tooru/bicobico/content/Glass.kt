package ink.tooru.bicobico.content

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.foundation.hover.SpatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.spatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.tween
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.MaterialHighlight

// Only the owning window or Augment has a material. Cards share that backdrop.
@Composable
internal fun Modifier.glassWindow(shape: Shape, material: Material): Modifier {
    val dark = primary.red > .5f
    return this.clip(shape).backgroundMaterial(enable = true,style = material,highlight = MaterialHighlight.Visible)
        .drawWithCache {
            val depth = when (material) {
                Material.Thick -> if (dark) Color.Black.copy(.09f) else Color.White.copy(.08f)
                Material.Thin -> if (dark) Color.Black.copy(.14f) else Color.White.copy(.18f)
                else -> Color.Transparent
            }
            val band = Size(size.width,minOf(size.height,104.dp.toPx()))
            val sheen = Brush.verticalGradient(listOf(Color.White.copy(.075f),Color.Transparent))
            onDrawBehind {
                if (depth.alpha > 0f) drawRect(depth)
                drawRect(sheen,size = band)
            }
        }
}

internal fun Modifier.cardTarget(label: String, shape: Shape, click: () -> Unit) =
    semantics { contentDescription = label }.clip(shape)
        .spatialHoverEffect { hover ->
            animation(tween(durationMillis = if (hover.isActive) 160 else 130)) {
                scale(if (hover.isActive) 1.016f else 1f)
                offset(x = 0.dp,y = if (hover.isActive) (-1.5).dp else 0.dp)
            }
        }.clickable(role = Role.Button,onClick = click)

// The gradient and fine rim are cached per size. The compositor animates a narrow
// reflection along the top edge without invalidating the list or reading gaze coordinates.
@Composable
internal fun GlassCard(label: String, onClick: () -> Unit, modifier: Modifier = Modifier.fillMaxWidth(),
                       radius: Dp = 18.dp, enabled: Boolean = true, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(radius)
    val dark = primary.red > .5f
    val group = remember { SpatialHoverEffectGroup.obtain() }
    val surface = if (enabled) modifier
        .spatialHoverEffectGroup(group.behavior(SpatialHoverEffectGroup.Behavior.Trigger))
        .cardTarget(label,shape,onClick)
    else modifier.clip(shape)
    Box(surface.drawWithCache {
        val fill = Brush.linearGradient(
            0f to Color.White.copy(if (dark) .135f else .42f),
            .58f to Color.White.copy(if (dark) .05f else .16f),
            1f to Color.White.copy(if (dark) .09f else .29f))
        val edge = Brush.linearGradient(
            0f to Color.White.copy(.46f), .34f to Color.White.copy(.12f),
            .74f to Color.White.copy(.065f), 1f to Color.White.copy(.25f))
        val stroke = Stroke(width = .75.dp.toPx().coerceAtLeast(1f))
        val inset = stroke.width / 2
        val origin = Offset(inset,inset)
        val extent = Size((size.width - stroke.width).coerceAtLeast(0f),(size.height - stroke.width).coerceAtLeast(0f))
        val corner = CornerRadius((radius.toPx() - inset).coerceAtLeast(0f))
        onDrawWithContent {
            drawRect(fill)
            drawContent()
            drawRoundRect(edge,origin,extent,corner,style = stroke)
        }
    }) {
        content()
        if (enabled) Spacer(Modifier.fillMaxWidth().height(44.dp)
            .spatialHoverEffectGroup(group.behavior(SpatialHoverEffectGroup.Behavior.Responder))
            .spatialHoverEffect { hover ->
                animation(tween(durationMillis = if (hover.isActive) 160 else 130)) {
                    alpha(if (hover.isActive) 1f else 0f)
                }
            }.drawWithCache {
                val glint = Brush.radialGradient(listOf(Color.White.copy(.23f),Color.Transparent),
                    center = Offset(size.width * .3f,0f),radius = size.height.coerceAtLeast(1f))
                onDrawBehind { drawRect(glint) }
            })
    }
}

// The navigation shell owns the floating surface and hit testing. Each equal-width item
// paints its slice of one moving capsule. Only drawing observes the animation clock.
internal fun Modifier.navigationLens(index: Int, active: Boolean, position: State<Float>, tint: Color) =
    semantics { selected = active }.drawWithCache {
        val gap = 4.dp.toPx()
        val stride = (size.width + gap) * if (layoutDirection == LayoutDirection.Rtl) -1 else 1
        val inset = 1.dp.toPx()
        val extent = Size((size.width - 2 * inset).coerceAtLeast(0f),(size.height - 2 * inset).coerceAtLeast(0f))
        val radius = CornerRadius(extent.height / 2)
        val fill = Brush.verticalGradient(listOf(Color.White.copy(.29f),tint.copy(.16f),Color.White.copy(.13f)))
        val edge = Brush.verticalGradient(listOf(Color.White.copy(.54f),Color.White.copy(.09f)))
        val stroke = Stroke(.85.dp.toPx())
        onDrawBehind {
            val dx = (position.value - index) * stride
            if (kotlin.math.abs(dx) < size.width + gap / 2) {
                clipRect(left = -gap / 2,right = size.width + gap / 2) {
                    translate(dx + inset,inset) {
                        drawRoundRect(fill,size = extent,cornerRadius = radius)
                        drawRoundRect(edge,size = extent,cornerRadius = radius,style = stroke)
                    }
                }
            }
        }
    }
