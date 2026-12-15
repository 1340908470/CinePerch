package ink.tooru.bicobico.content

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.tween

// Gaze feedback runs in the compositor. Only fade the feedback layer, never the label.
internal fun Modifier.popupHover(active: Boolean) = spatialHoverEffect { state ->
    val visible = active || state.isActive
    animation(tween(durationMillis = if (visible) 100 else 80)) {
        alpha(if (visible) 1f else 0f)
    }
}

@Composable
private fun PopupTarget(modifier: Modifier, shape: RoundedCornerShape, tint: Color,
                        onClick: () -> Unit, content: @Composable () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    Box(modifier.clip(shape).clickable(interactionSource = interactions,indication = null,
        role = Role.Button,onClick = onClick),contentAlignment = Alignment.Center) {
        Spacer(Modifier.matchParentSize().popupHover(hovered || focused || pressed)
            .background(tint.copy(if (pressed) .28f else .18f),shape))
        content()
    }
}

@Composable
internal fun PopupAction(label: String, icon: Int, featured: Boolean = false,
                        compact: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(if (compact) 22.dp else 14.dp)
    val color = if (featured) pink else primary
    val base = if (featured && !compact) Modifier.background(pink.copy(.09f),shape) else Modifier
    PopupTarget(base,shape,if (featured) pink else accent,onClick) {
        Row((if (compact) Modifier else Modifier.fillMaxWidth())
            .heightIn(min = if (compact) 42.dp else 46.dp).padding(horizontal = 14.dp,vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 12.dp)) {
            Icon(painterResource(icon),null,Modifier.size(if (compact) 19.dp else 21.dp),tint = color)
            Text(label,color = color,fontSize = 16.sp,maxLines = 1)
        }
    }
}

@Composable
internal fun PopupFooter(label: String, onClick: () -> Unit) {
    Column {
        Spacer(Modifier.padding(horizontal = 12.dp,vertical = 3.dp).fillMaxWidth().height(1.dp)
            .background(primary.copy(.10f)))
        PopupTarget(Modifier.fillMaxWidth().height(42.dp),RoundedCornerShape(14.dp),accent,onClick) {
            Text(label,color = secondary,fontSize = 16.sp)
        }
    }
}
