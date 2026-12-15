package ink.tooru.bicobico.content

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.menu.Menu
import java.text.BreakIterator
import kotlin.math.roundToInt

// A drag can start at either end. Keep emoji and inline controls indivisible.
internal class BodySelection(text: String, private val inline: List<IntRange>) {
    private val characters = BreakIterator.getCharacterInstance().apply { setText(text) }

    fun unitAt(index: Int): IntRange {
        inline.firstOrNull { index in it }?.let { return it }
        val end = characters.following(index)
        return characters.previous() until end
    }

    fun drag(anchor: IntRange, index: Int): IntRange {
        val end = unitAt(index)
        return minOf(anchor.first,end.first)..maxOf(anchor.last,end.last)
    }
}

private fun TextLayoutResult.hit(position: Offset, limit: Int): Int {
    val offset = getOffsetForPosition(position).coerceIn(0,limit)
    // getOffsetForPosition returns a caret, including the trailing edge of a glyph.
    return if (offset > 0 && getBoundingBox(offset - 1).contains(position)) offset - 1
        else offset.coerceAtMost(limit - 1)
}

@Composable
internal fun SelectableBody(text: AnnotatedString, style: TextStyle, lines: Int,
                            inline: Map<String,InlineTextContent> = emptyMap()) {
    val context = LocalContext.current
    val highlight = accent.copy(alpha = .32f)
    var layout by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    var selection by remember(text) { mutableStateOf<IntRange?>(null) }
    var menuAt by remember(text) { mutableStateOf<IntOffset?>(null) }
    fun clear() { menuAt = null; selection = null }

    Box {
        BasicText(text,style = style,inlineContent = inline,maxLines = lines,overflow = TextOverflow.Ellipsis,
            onTextLayout = { layout = it },
            modifier = Modifier.drawBehind {
                val result = layout ?: return@drawBehind
                val range = selection ?: return@drawBehind
                drawPath(result.getPathForRange(range.first,range.last + 1),highlight)
            }.pointerInput(text) {
                var units: BodySelection? = null
                var anchor = IntRange.EMPTY
                var dragging = false
                var limit = 0
                var point = Offset.Zero
                detectDragGesturesAfterLongPress(
                    onDragStart = { position ->
                        clear()
                        dragging = false
                        val result = layout ?: return@detectDragGesturesAfterLongPress
                        limit = result.getLineEnd(result.lineCount - 1,visibleEnd = true)
                        if (limit == 0) return@detectDragGesturesAfterLongPress
                        point = position
                        val index = result.hit(position,limit)
                        val spans = result.layoutInput.placeholders.map { it.start until it.end }
                        val boundaries = BodySelection(text.text,spans)
                        units = boundaries
                        anchor = boundaries.unitAt(index)
                        val word = result.getWordBoundary(index)
                        selection = if (spans.any { index in it } || word.collapsed) anchor
                            else minOf(word.start,anchor.first) until minOf(maxOf(word.end,anchor.last + 1),limit)
                    },
                    onDrag = { change, _ ->
                        val boundaries = units ?: return@detectDragGesturesAfterLongPress
                        val result = layout ?: return@detectDragGesturesAfterLongPress
                        point = change.position
                        val index = result.hit(point,limit)
                        if (index !in anchor) dragging = true
                        if (dragging) selection = boundaries.drag(anchor,index)
                    },
                    onDragCancel = { units = null; clear() },
                    onDragEnd = {
                        units = null
                        val result = layout
                        if (selection != null && result != null) {
                            val line = result.getLineForVerticalPosition(point.y)
                            menuAt = IntOffset(point.x.roundToInt().coerceIn(0,size.width),
                                result.getLineBottom(line).roundToInt() + 6.dp.roundToPx())
                        }
                    }
                )
            })
        val range = selection
        val point = menuAt
        if (point != null && range != null) Box(Modifier.offset { point }.size(1.dp)) {
            Menu(positionProvider = panelMenuPosition(),onDismissRequest = { clear() }) {
                Row(Modifier.padding(8.dp),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Action("复制") {
                        val message = try {
                            val clipboard = requireNotNull(context.getSystemService(ClipboardManager::class.java))
                            clipboard.setPrimaryClip(ClipData.newPlainText("选中文本",text.text.substring(range)))
                            "已复制"
                        } catch (_: Exception) { "系统剪贴板不可用" }
                        clear()
                        Toast.makeText(context,message,Toast.LENGTH_SHORT).show()
                    }
                    if (range != text.text.indices && layout?.hasVisualOverflow == false)
                        Action("全选") { selection = text.text.indices }
                }
            }
        }
    }
}
