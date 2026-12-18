package ink.tooru.bicobico.content

import androidx.compose.foundation.text.*
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalContext
import com.pico.spatial.ui.design.menu.Menu
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.pico.spatial.ui.design.Icon
import ink.tooru.bicobico.R
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.PicoTheme
import ink.tooru.bicobico.player.Playback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

@Composable
internal fun EmoteText(body: String, icons: Map<String,String>, font: Int, line: Int, lines: Int = Int.MAX_VALUE,
                       author: String = "", authorId: Long = 0, mentions: Map<String,Long> = emptyMap(),
                       player: Playback? = null, textColor: Color = primary, linkTitles: Map<String,String>? = null,
                       selectable: Boolean = false) {
    val detectLinks = linkTitles != null
    val duration = if (player != null && !player.live && player.ready) player.duration else 0L
    val links = remember(body,detectLinks) { if (detectLinks) webLinks(body) else emptyList() }
    fun overlapsLink(range: IntRange) = links.any { it.range.first <= range.last && range.first <= it.range.last }
    val times = remember(body,duration,links) { videoTimes(body,duration).filterNot { overlapsLink(it.range) } }
    if (icons.isEmpty() && author.isBlank() && mentions.isEmpty() && times.isEmpty() && links.isEmpty()) {
        if (selectable) SelectableBody(AnnotatedString(body),
            PicoTheme.typography.bodyMedium.copy(color = textColor,fontSize = font.sp,lineHeight = line.sp),lines)
        else Text(body,fontSize = font.sp,lineHeight = line.sp,color = textColor,maxLines = lines,overflow = TextOverflow.Ellipsis)
        return
    }
    val people = remember(author,authorId,mentions) {
        buildMap {
            if (author.isNotBlank()) put("sender",author to authorId)
            mentions.forEach { (name,mid) -> put("mention:$name",name to mid) }
        }
    }
    val annotated = remember(body,icons,author,mentions,times,links) {
        buildAnnotatedString {
            if (author.isNotBlank()) appendInlineContent("sender",author)
            val keys = (icons.keys + mentions.keys).filter(String::isNotEmpty).sortedByDescending { it.length }
            var start = 0
            val targets = (times.map { it.range to "time:${it.range.first}" } +
                links.map { it.range to "link:${it.range.first}" }).sortedBy { it.first.first }
            var index = 0
            fun appendUntil(end: Int) {
                while (index < targets.size && targets[index].first.first < end) {
                    val (range,key) = targets[index++]
                    if (range.first < start || range.last >= end) continue
                    append(body.substring(start,range.first))
                    appendInlineContent(key,body.substring(range))
                    start = range.last + 1
                }
                append(body.substring(start,end))
            }
            if (keys.isNotEmpty()) {
                val regex = Regex(keys.joinToString("|") { key ->
                    if (key in mentions) Regex.escape(key)+"(?![\\p{L}\\p{N}_-])" else Regex.escape(key)
                })
                regex.findAll(body).forEach { m ->
                    if (overlapsLink(m.range)) return@forEach
                    appendUntil(m.range.first)
                    appendInlineContent(if (m.value in mentions) "mention:${m.value}" else m.value,m.value)
                    start = m.range.last + 1
                }
            }
            appendUntil(body.length)
        }
    }
    val inline = icons.mapValuesTo(mutableMapOf()) { (key,url) ->
        InlineTextContent(Placeholder(line.sp,line.sp,PlaceholderVerticalAlign.TextCenter)) {
            // The inline placeholder already constrains the image size.
            var failed by remember(url) { mutableStateOf(false) }
            if (failed) Text(key,color = secondary,fontSize = 9.sp,maxLines = 2)
            else AsyncImage(url,key,Modifier.fillMaxSize(),onError = { failed = true })
        }
    }
    if (people.isNotEmpty() || times.isNotEmpty() || links.isNotEmpty()) {
        // A real inline control gives PICO a separate gaze target inside the clickable thread preview.
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val visit = LocalCreator.current
        val owner = LocalSpaceOwner.current
        val style = PicoTheme.typography.bodyMedium.copy(fontSize = font.sp,lineHeight = line.sp,fontWeight = FontWeight.SemiBold)
        links.forEach { link ->
            val supplied = linkTitles?.get(link.original) ?: linkTitles?.get(link.url)
            val label = key(link.url,supplied) {
                val title by produceState(supplied) {
                    if (supplied.isNullOrBlank()) value = pageTitle(link.url)
                }
                link.label(title)
            }
            val pixels = measurer.measure(label,style,softWrap = false,maxLines = 1).size.width
            val iconSize = with(density) { style.fontSize.toDp() }
            val width = with(density) { (pixels.toDp() + iconSize + LinkGap + 12.dp).coerceAtMost(212.dp).toSp() }
            inline["link:${link.range.first}"] = InlineTextContent(Placeholder(width,line.sp,PlaceholderVerticalAlign.TextCenter)) {
                WebLinkTarget(label,link,style,iconSize)
            }
        }
        if (player != null) times.forEach { time ->
            val label = body.substring(time.range)
            val pixels = measurer.measure(label,style,softWrap = false,maxLines = 1).size.width
            val width = with(density) { (pixels.toDp() + 12.dp).toSp() }
            inline["time:${time.range.first}"] = InlineTextContent(Placeholder(width,line.sp,PlaceholderVerticalAlign.TextCenter)) {
                Box(Modifier.fillMaxSize().semantics { contentDescription = "跳转到 $label" }
                    .textTarget { if (time.millis <= player.duration) player.seek(time.millis) },
                    contentAlignment = Alignment.Center) {
                    Text(label,style = style,color = accent,maxLines = 1)
                }
            }
        }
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
    val style = TextStyle(color = textColor,fontSize = font.sp,lineHeight = line.sp)
    if (selectable) SelectableBody(annotated,style,lines,inline)
    else BasicText(annotated,style = style,
        inlineContent = inline,maxLines = lines,overflow = TextOverflow.Ellipsis)
}

private val LinkGap = 3.dp

@Composable
private fun WebLinkTarget(label: String, link: WebLink, style: TextStyle, iconSize: androidx.compose.ui.unit.Dp) {
    val url = link.url
    val context = LocalContext.current
    var expanded by remember(url) { mutableStateOf(false) }
    fun notifyUser(message: String) = Toast.makeText(context,message,Toast.LENGTH_SHORT).show()
    Box(Modifier.fillMaxSize().semantics { contentDescription = url }.textTarget { expanded = true },
        contentAlignment = Alignment.CenterStart) {
        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(LinkGap)) {
            Icon(painterResource(R.drawable.ic_link),null,Modifier.size(iconSize),tint = accent)
            Text(label,style = style,color = accent,maxLines = 1,overflow = TextOverflow.Ellipsis)
        }
        if (expanded) Menu(positionProvider = panelMenuPosition(), onDismissRequest = { expanded = false }) {
            Column(Modifier.width(224.dp).padding(9.dp),verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(link.original,Modifier.padding(horizontal = 14.dp,vertical = 8.dp),
                    color = secondary,fontSize = 13.sp,maxLines = 3,overflow = TextOverflow.Ellipsis)
                PopupAction("打开链接",R.drawable.ic_globe,featured = true) {
                    expanded = false
                    try {
                        val uri = Uri.parse(url).normalizeScheme()
                        // Resolve a generic web address so verified app links still go to the browser.
                        context.startActivity(Intent(Intent.ACTION_VIEW,uri).apply {
                            selector = Intent(Intent.ACTION_VIEW,Uri.parse("${uri.scheme}:"))
                                .addCategory(Intent.CATEGORY_BROWSABLE)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    } catch (_: Exception) { notifyUser("无法打开浏览器，请复制链接") }
                }
                PopupAction("复制链接",R.drawable.ic_copy) {
                    expanded = false
                    try {
                        val clipboard = requireNotNull(context.getSystemService(ClipboardManager::class.java))
                        clipboard.setPrimaryClip(ClipData.newPlainText("链接",link.original))
                        notifyUser("已复制链接")
                    } catch (_: Exception) { notifyUser("系统剪贴板不可用") }
                }
            }
        }
    }
}
