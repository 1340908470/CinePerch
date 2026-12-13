package ink.tooru.bicobico.content

import androidx.compose.foundation.text.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.PicoTheme

@Composable
internal fun EmoteText(body: String, icons: Map<String,String>, font: Int, line: Int, lines: Int = Int.MAX_VALUE,
                       author: String = "", authorId: Long = 0, mentions: Map<String,Long> = emptyMap()) {
    if (icons.isEmpty() && author.isBlank() && mentions.isEmpty()) {
        Text(body,fontSize = font.sp,lineHeight = line.sp,color = primary,maxLines = lines,overflow = TextOverflow.Ellipsis)
        return
    }
    val people = remember(author,authorId,mentions) {
        buildMap {
            if (author.isNotBlank()) put("sender",author to authorId)
            mentions.forEach { (name,mid) -> put("mention:$name",name to mid) }
        }
    }
    val annotated = remember(body,icons,author,mentions) {
        buildAnnotatedString {
            if (author.isNotBlank()) appendInlineContent("sender",author)
            val keys = (icons.keys + mentions.keys).filter(String::isNotEmpty).sortedByDescending { it.length }
            var start = 0
            if (keys.isNotEmpty()) {
                val regex = Regex(keys.joinToString("|") { key ->
                    if (key in mentions) Regex.escape(key)+"(?![\\p{L}\\p{N}_-])" else Regex.escape(key)
                })
                regex.findAll(body).forEach { m ->
                    append(body.substring(start,m.range.first))
                    appendInlineContent(if (m.value in mentions) "mention:${m.value}" else m.value,m.value)
                    start = m.range.last + 1
                }
            }
            append(body.substring(start))
        }
    }
    val inline = icons.mapValuesTo(mutableMapOf()) { (key,url) ->
        InlineTextContent(Placeholder(line.sp,line.sp,PlaceholderVerticalAlign.TextCenter)) {
            SubcomposeAsyncImage(url,key,Modifier.fillMaxSize(),error = {
                Text(key,color = secondary,fontSize = 9.sp,maxLines = 2)
            })
        }
    }
    if (people.isNotEmpty()) {
        // A real inline control gives PICO a separate gaze target inside the clickable thread preview.
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val visit = LocalCreator.current
        val owner = LocalSpaceOwner.current
        val style = PicoTheme.typography.bodyMedium.copy(fontSize = font.sp,lineHeight = line.sp,fontWeight = FontWeight.SemiBold)
        people.forEach { (key,person) ->
            val (label,mid) = person
            val pixels = measurer.measure(label,style,softWrap = false,maxLines = 1).size.width
            val width = with(density) { (pixels.toDp().value.coerceIn(24f,144f)+13f).dp.toSp() }
            inline[key] = InlineTextContent(Placeholder(width,line.sp,PlaceholderVerticalAlign.TextCenter)) {
                val modifier = Modifier.fillMaxSize()
                Box(if (canVisitCreator(mid,owner)) modifier.textTarget { visit(mid) } else modifier,
                    contentAlignment = Alignment.CenterStart) {
                    Text(label,style = style,color = accent,
                        maxLines = 1,overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    BasicText(annotated,style = TextStyle(color = primary,fontSize = font.sp,lineHeight = line.sp),
        inlineContent = inline,maxLines = lines,overflow = TextOverflow.Ellipsis)
}
