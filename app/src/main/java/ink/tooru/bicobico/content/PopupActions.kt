package ink.tooru.bicobico.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.Text

@Composable
internal fun PopupAction(label: String, icon: Int, featured: Boolean = false,
                        compact: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(if (compact) 22.dp else 14.dp)
    val color = if (featured) pink else primary
    Row((if (compact) Modifier else Modifier.fillMaxWidth())
        .heightIn(min = if (compact) 42.dp else 46.dp)
        .then(if (featured && !compact) Modifier.background(pink.copy(.09f),shape) else Modifier)
        .target(shape,onClick).padding(horizontal = 14.dp,vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 12.dp)) {
        Icon(painterResource(icon),null,Modifier.size(if (compact) 19.dp else 21.dp),tint = color)
        Text(label,color = color,fontSize = 16.sp,maxLines = 1)
    }
}

@Composable
internal fun PopupFooter(label: String, onClick: () -> Unit) {
    Column {
        Spacer(Modifier.padding(horizontal = 12.dp,vertical = 3.dp).fillMaxWidth().height(1.dp)
            .background(primary.copy(.10f)))
        Box(Modifier.fillMaxWidth().height(42.dp).target(onClick),contentAlignment = Alignment.Center) {
            Text(label,color = secondary,fontSize = 16.sp)
        }
    }
}
