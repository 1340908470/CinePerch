package ink.tooru.bicobico.content

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.PopupPositionProvider
import com.pico.spatial.ui.design.windows.SpatialPopup
import ink.tooru.bicobico.R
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

    // The stationary caret stays fixed, even when the moving caret crosses it.
    fun resize(fixed: Int, caret: Int, previous: IntRange): IntRange = when {
        caret < fixed -> unitAt(caret).first until fixed
        caret > fixed -> fixed..unitAt(caret - 1).last
        else -> previous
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
    var editing by remember(text) { mutableStateOf(false) }
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    fun clear() { editing = false; selection = null }

    Box(Modifier.onGloballyPositioned { coordinates = it }) {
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

                detectDragGesturesAfterLongPress(
                    onDragStart = { position ->
                        clear()
                        dragging = false
                        val result = layout ?: return@detectDragGesturesAfterLongPress
                        limit = result.getLineEnd(result.lineCount - 1,visibleEnd = true)
                        if (limit == 0) return@detectDragGesturesAfterLongPress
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
                        val index = result.hit(change.position,limit)
                        if (index !in anchor) dragging = true
                        if (dragging) selection = boundaries.drag(anchor,index)
                    },
                    onDragCancel = { units = null; clear() },
                    onDragEnd = {
                        units = null
                        editing = selection != null
                    }
                )
            })
        val range = selection
        val result = layout
        val bounds = coordinates
        if (editing && range != null && result != null && bounds?.isAttached == true) {
            SelectionPopup(result,range,bounds,{ selection = it },::clear) {
                PopupAction("复制",R.drawable.ic_copy,featured = true,compact = true) {
                    val message = try {
                        val clipboard = requireNotNull(context.getSystemService(ClipboardManager::class.java))
                        clipboard.setPrimaryClip(ClipData.newPlainText("选中文本",text.text.substring(range)))
                        "已复制"
                    } catch (_: Exception) { "系统剪贴板不可用" }
                    clear()
                    Toast.makeText(context,message,Toast.LENGTH_SHORT).show()
                }
                if (range != text.text.indices && !result.hasVisualOverflow) {
                    Spacer(Modifier.width(1.dp).height(18.dp).background(primary.copy(.16f)))
                    PopupAction("全选",R.drawable.ic_select_all,compact = true) { selection = text.text.indices }
                }
            }
        }
    }
}

private fun TextLayoutResult.endpoint(index: Int, start: Boolean): Offset {
    val line = getLineForOffset(index)
    val box = getBoundingBox(index)
    val rtl = getBidiRunDirection(index) == androidx.compose.ui.text.style.ResolvedTextDirection.Rtl
    return Offset(if (start != rtl) box.left else box.right,
        if (start) getLineTop(line) else getLineBottom(line))
}

@Composable
private fun BoxScope.SelectionPopup(result: TextLayoutResult, range: IntRange, bounds: LayoutCoordinates,
                           select: (IntRange) -> Unit, dismiss: () -> Unit, actions: @Composable () -> Unit) {
    // Keep both handles and the toolbar in one input surface. Moving a handle or
    // swapping ends must not move the coordinate space under the active pointer.
    val density = LocalDensity.current
    val window = bounds.findRootCoordinates().size
    val textOrigin = bounds.positionInWindow().round()
    val visible = bounds.boundsInWindow()
    val margin = with(density) { 100.dp.roundToPx() }
    val panel = LocalTiltedPanel.current ?: (0 until window.width)
    val width = maxOf(result.size.width + margin / 2,2 * margin).coerceAtMost(panel.last + 1 - panel.first)
    val left = (textOrigin.x + (result.size.width - width) / 2).coerceIn(panel.first,panel.last + 1 - width)
    val top = (visible.top.roundToInt() - margin).coerceAtLeast(0)
    val bottom = (visible.bottom.roundToInt() + margin).coerceAtMost(window.height)
    val origin = textOrigin - IntOffset(left,top)
    val provider = remember(left,top) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                layoutDirection: LayoutDirection, popupContentSize: IntSize) = IntOffset(left,top)
        }
    }
    // A raised spatial popup projects slightly larger than the text. Draw the
    // tips in the text plane so they stay attached even at the panel edges.
    val start = result.endpoint(range.first,true)
    val end = result.endpoint(range.last,false)
    val startSource = remember { MutableInteractionSource() }
    val endSource = remember { MutableInteractionSource() }
    val overStart by startSource.collectIsHoveredAsState()
    val overEnd by endSource.collectIsHoveredAsState()
    var fixedCaret by remember { mutableStateOf<Int?>(null) }
    val dragging = fixedCaret != null
    Box(Modifier.matchParentSize()) {
        SelectionHandle(start,true,if (dragging) fixedCaret == range.last + 1 else overStart)
        SelectionHandle(end,false,if (dragging) fixedCaret == range.first else overEnd)
    }
    val current by rememberUpdatedState(range)
    var menuSize by remember { mutableStateOf(IntSize.Zero) }
    SpatialPopup(onDismissRequest = dismiss,popupPositionProvider = provider,
        defaultMinWidth = Dp.Unspecified,defaultMinHeight = Dp.Unspecified,disableMaterialBackground = true) {
        Box(Modifier.size(with(density) { width.toDp() },with(density) { (bottom - top).toDp() })
            .pointerInput(result,origin) {
                val units = BodySelection(result.layoutInput.text.text,result.layoutInput.placeholders.map { it.start until it.end })
                val limit = result.getLineEnd(result.lineCount - 1,visibleEnd = true)
                val radius = HandleRadius.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val initial = current
                    val a = result.endpoint(initial.first,true) + origin.toOffset()
                    val b = result.endpoint(initial.last,false) + origin.toOffset()
                    val above = (down.position - a + Offset(0f,HandleOffset.toPx())).getDistance()
                    val below = (down.position - b - Offset(0f,HandleOffset.toPx())).getDistance()
                    if (minOf(above,below) > radius) {
                        if (waitForUpOrCancellation() != null) dismiss()
                        return@awaitEachGesture
                    }
                    down.consume()
                    val fromStart = above < below
                    val fixed = if (fromStart) initial.last + 1 else initial.first
                    val edge = if (fromStart) a else b
                    val line = result.getLineForOffset(if (fromStart) initial.first else initial.last)
                    val caret = Offset(edge.x - origin.x,(result.getLineTop(line) + result.getLineBottom(line)) / 2)
                    fixedCaret = fixed
                    try {
                        drag(down.id) { change ->
                            change.consume()
                            val point = caret + (change.position - down.position)
                            val offset = result.getOffsetForPosition(point).coerceIn(0,limit)
                            select(units.resize(fixed,offset,current))
                        }
                    } finally { fixedCaret = null }
                }
            }) {
            if (!dragging) {
                HandleHover(start + origin.toOffset(),true,startSource,overStart)
                HandleHover(end + origin.toOffset(),false,endSource,overEnd)
            }
            if (!dragging) Row(Modifier.offset {
                val gap = 32.dp.roundToPx()
                val below = origin.y + end.y.roundToInt() + gap
                val above = origin.y + start.y.roundToInt() - gap - menuSize.height
                val y = if (below + menuSize.height <= bottom - top || above < 0) below else above
                IntOffset((origin.x + end.x.roundToInt() - menuSize.width / 2).coerceIn(0,(width - menuSize.width).coerceAtLeast(0)),
                    y.coerceIn(0,(bottom - top - menuSize.height).coerceAtLeast(0)))
            }.onSizeChanged { menuSize = it }.background(panelBacking,RoundedCornerShape(26.dp)).padding(5.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { actions() }
        }
    }
}

@Composable
private fun HandleHover(edge: Offset, start: Boolean, source: MutableInteractionSource, hovered: Boolean) {
    val color = accent
    // Hit testing belongs to the transparent popup above the text, just like dragging.
    Canvas(Modifier.offset {
        val y = if (start) -HandleOffset else HandleOffset
        edge.round() + IntOffset(-HandleRadius.roundToPx(),(y - HandleRadius).roundToPx())
    }.size(HandleRadius * 2).clip(CircleShape).popupHover(hovered).hoverable(source)) {
        // Feather the halo so the raised input plane doesn't leave a hard offset rim.
        drawCircle(Brush.radialGradient(
            0f to color.copy(.36f), .62f to color.copy(.34f), 1f to color.copy(0f),
            radius = center.x))
    }
}

private val HandleRadius = 22.dp
private val HandleOffset = 12.dp

@Composable
private fun SelectionHandle(edge: Offset, start: Boolean, active: Boolean) {
    val color = accent
    Canvas(Modifier.offset {
        IntOffset(edge.x.roundToInt() - HandleOffset.roundToPx(),edge.y.roundToInt() - if (start) (HandleOffset * 2).roundToPx() else 0)
    }.requiredSize(HandleOffset * 2).semantics { contentDescription = if (start) "选区起点" else "选区终点" }) {
        val x = center.x
        val tip = if (start) size.height else 0f
        val d = (if (start) -1.dp.toPx() else 1.dp.toPx()) * if (active) 1.2f else 1f
        drawPath(Path().apply {
            moveTo(x,tip)
            cubicTo(x + 2*d,tip + 5*d,x + 9*d,tip + 7*d,x + 9*d,tip + 14*d)
            cubicTo(x + 9*d,tip + 26*d,x - 9*d,tip + 26*d,x - 9*d,tip + 14*d)
            cubicTo(x - 9*d,tip + 7*d,x - 2*d,tip + 5*d,x,tip)
            close()
        },color)
    }
}
