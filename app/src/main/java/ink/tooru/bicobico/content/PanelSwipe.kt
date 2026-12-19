package ink.tooru.bicobico.content

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal fun rightPanelTabs(live: Boolean, playlist: Boolean, feed: Boolean): List<Int> =
    if (live) listOf(1) else listOfNotNull(0.takeIf { playlist },3.takeIf { feed },1,2)

internal fun horizontalIntent(dx: Float, dy: Float) = abs(dx) > abs(dy) * 1.25f

internal fun <T> swipeTarget(tabs: List<T>, current: T, dx: Float, threshold: Float): T? {
    val index = tabs.indexOf(current)
    if (index < 0 || abs(dx) < threshold) return null
    return tabs.getOrNull(index + if (dx < 0) 1 else -1)
}

internal fun <T> Modifier.panelSwipe(tabs: List<T>, current: T, select: (T) -> Unit): Modifier {
    if (tabs.size < 2) return this
    return pointerInput(tabs,current) {
        val slop = viewConfiguration.touchSlop
        val threshold = maxOf(42.dp.toPx(),slop * 2)
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var horizontal = false
            while (true) {
                // Main pass gives nested sliders, text selection and scrolling children first refusal.
                val event = awaitPointerEvent()
                val change = event.changes.singleOrNull() ?: break
                if (change.id != down.id || change.isConsumed) break
                val delta = change.position - down.position
                if (!horizontal) {
                    if (!change.pressed) break
                    if (maxOf(abs(delta.x),abs(delta.y)) <= slop) continue
                    if (!horizontalIntent(delta.x,delta.y)) break
                    horizontal = true
                }
                change.consume()
                if (!change.pressed) {
                    swipeTarget(tabs,current,delta.x,threshold)?.let(select)
                    break
                }
            }
        }
    }
}

private val panelSnap = spring<Float>(dampingRatio = .84f, stiffness = 480f)

internal fun indicatorCenter(centers: Map<Int,Float>, position: Float): Float? {
    val start = position.toInt()
    val from = centers[start] ?: return null
    val to = centers[start + 1] ?: from
    return from + (to - from) * (position - start)
}

internal class PanelMotion(val pager: PagerState) {
    val centers = mutableStateMapOf<Int,Float>()
    val position get() = (pager.currentPage + pager.currentPageOffsetFraction)
        .coerceIn(0f,(pager.pageCount - 1).toFloat())
}

internal fun Modifier.tabCenter(motion: PanelMotion, index: Int) = onPlaced {
    motion.centers[index] = it.positionInParent().x + it.size.width / 2f
}

@Composable
internal fun Modifier.tabIndicator(motion: PanelMotion): Modifier {
    val color = pink
    return drawBehind {
        val x = indicatorCenter(motion.centers,motion.position) ?: return@drawBehind
        val w = 26.dp.toPx()
        val h = 4.dp.toPx()
        drawRoundRect(color,Offset(x-w/2,size.height-h-3.dp.toPx()),Size(w,h),CornerRadius(h/2))
    }
}

@Composable
internal fun <T : Any> rememberPanelMotion(tabs: List<T>, selected: T, select: (T) -> Unit): PanelMotion = key(tabs) {
    val index = tabs.indexOf(selected).coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = index) { tabs.size }
    val onSelect by rememberUpdatedState(select)
    LaunchedEffect(pager,index) {
        // A drag may interrupt a tab click. Keep observing after the animation is cancelled.
        if (pager.currentPage != index || pager.currentPageOffsetFraction != 0f) {
            launch { pager.animateScrollToPage(index,animationSpec = panelSnap) }.join()
        }
        snapshotFlow { if (pager.isScrollInProgress) null else pager.currentPage }.collect { page ->
            if (page != null && page != index) onSelect(tabs[page])
        }
    }
    remember(pager) { PanelMotion(pager) }
}

@Composable
internal fun <T : Any> ColumnScope.PanelPager(
    tabs: List<T>, motion: PanelMotion, enabled: Boolean = true,
    content: @Composable ColumnScope.(T) -> Unit
) {
    val pager = motion.pager
    HorizontalPager(
        state = pager, modifier = Modifier.weight(1f).fillMaxWidth(),
        pageSpacing = 16.dp,
        userScrollEnabled = enabled && tabs.size > 1,
        flingBehavior = PagerDefaults.flingBehavior(
            state = pager,
            pagerSnapDistance = PagerSnapDistance.atMost(1),
            snapPositionalThreshold = .15f,
            snapAnimationSpec = panelSnap
        )
    ) { page ->
        Column(Modifier.fillMaxSize()) { content(tabs[page]) }
    }
}
