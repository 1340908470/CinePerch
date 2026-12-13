package ink.tooru.bicobico.content

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import com.pico.spatial.ui.design.Icon
import ink.tooru.bicobico.R
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable internal fun refreshGrid() = rememberLazyGridState().also { RefreshViewport(it) }
@Composable internal fun refreshList() = rememberLazyListState().also { RefreshViewport(it) }
@Composable internal fun refreshScroll() = rememberScrollState().also { RefreshViewport(it) }

internal val LocalRefresh = staticCompositionLocalOf<RefreshControl?> { null }

@Composable
internal fun rememberRefreshControl(): RefreshControl {
    val scope = rememberCoroutineScope()
    return remember(scope) { RefreshControl(scope) }
}

/** The innermost visible scrollable handles tab reselection and the page's refresh button. */
internal class RefreshControl(private val scope: CoroutineScope) {
    var child: RefreshControl? = null
    var viewport: ScrollableState? = null
    var enabled = true
    var reload: () -> Unit = {}
    var animating by mutableStateOf(false)
        private set
    val atTop get() = viewport?.canScrollBackward != true
    private var scrolling: Job? = null

    private suspend fun top(animated: Boolean) {
        when (val state = viewport) {
            is LazyGridState -> if (animated) state.animateScrollToItem(0) else state.scrollToItem(0)
            is LazyListState -> if (animated) state.animateScrollToItem(0) else state.scrollToItem(0)
            is LazyStaggeredGridState -> if (animated) state.animateScrollToItem(0) else state.scrollToItem(0)
            is ScrollState -> if (animated) state.animateScrollTo(0) else state.scrollTo(0)
        }
    }

    fun reselect() {
        child?.let { it.reselect(); return }
        if (atTop) refresh()
        else if (scrolling?.isActive != true) scrolling = scope.launch { top(true) }
    }

    fun refresh() {
        child?.let { it.refresh(); return }
        if (!enabled || animating) return
        animating = true
        scrolling?.cancel()
        scope.launch {
            try {
                if (!atTop) top(false)
                reload()
                delay(480)
            } finally { animating = false }
        }
    }
}

@Composable
internal fun RefreshViewport(state: ScrollableState) {
    val control = LocalRefresh.current ?: return
    DisposableEffect(state,control) {
        control.viewport = state
        onDispose { if (control.viewport === state) control.viewport = null }
    }
}

@Composable
internal fun PullRefresh(modifier: Modifier = Modifier.fillMaxSize(), enabled: Boolean = true,
                         control: RefreshControl = rememberRefreshControl(), refreshing: Boolean = false,
                         refresh: () -> Unit, content: @Composable () -> Unit) {
    val parent = LocalRefresh.current
    DisposableEffect(parent,control) {
        parent?.child = control
        onDispose { if (parent?.child === control) parent.child = null }
    }
    SideEffect { control.reload = refresh; control.enabled = enabled }
    val threshold = with(LocalDensity.current) { 76.dp.toPx() }
    val gesture = remember(control, threshold) { PullGesture(control,threshold) }
    // Some PICO input streams send scroll deltas but no touch release or fling.
    val wheel = gesture.wheelSequence
    LaunchedEffect(wheel) {
        if (wheel > 0 && !gesture.pressed) { delay(180); gesture.finish() }
    }
    val running = control.animating || refreshing
    val fraction = gesture.distance / threshold
    val resting by animateFloatAsState(if (running) 1f else fraction,
        animationSpec = if (gesture.distance > 0) snap() else tween(210), label = "refresh rebound")
    val progress = if (gesture.distance > 0) fraction else resting
    val shift = with(LocalDensity.current) { (54.dp.toPx() * progress).roundToInt() }
    Box(modifier.clipToBounds().nestedScroll(gesture).pointerInput(gesture) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // Eligibility belongs to the whole press, even when a list reaches the top halfway through it.
            var eligible = gesture.available()
            gesture.beginPress()
            var captured = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        if (captured) change.consume()
                        gesture.finish()
                        break
                    }
                    if (event.changes.count { it.pressed } > 1) {
                        eligible = false
                        captured = false
                        gesture.move(0f)
                    }
                    if (!eligible) continue
                    val delta = change.position - down.position
                    if (!captured) {
                        if ((abs(delta.x) > viewConfiguration.touchSlop && abs(delta.x) > abs(delta.y)) ||
                            delta.y < -viewConfiguration.touchSlop || !gesture.available()) {
                            eligible = false
                            continue
                        }
                        if (delta.y <= viewConfiguration.touchSlop) continue
                        captured = true
                    }
                    gesture.move(delta.y - viewConfiguration.touchSlop)
                    change.consume()
                }
            } finally { gesture.pressed = false; gesture.move(0f) }
        }
    }) {
        if (progress > .001f) {
            val rotation = if (running) {
                val transition = rememberInfiniteTransition(label = "refresh")
                val angle by transition.animateFloat(0f,360f,
                    infiniteRepeatable(tween(730, easing = LinearEasing)), label = "spin")
                angle
            } else progress * 270f
            Box(Modifier.align(Alignment.TopCenter).offset { IntOffset(0,(shift - 44.dp.toPx()).roundToInt()) }
                .size(36.dp).background(if (fraction >= 1 || running) pink else primary.copy(.12f),CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_refresh), if (running) "正在刷新" else if (fraction >= 1) "松开刷新" else "下拉刷新",
                    Modifier.size(20.dp).rotate(rotation), tint = if (fraction >= 1 || running)
                        (if (pink.red > .9f) Color.Black else Color.White) else primary)
            }
        }
        Box(Modifier.fillMaxSize().offset { IntOffset(0,shift) }) {
            CompositionLocalProvider(LocalRefresh provides control, content = content)
        }
    }
}

internal class WheelPullGate {
    private var last = -1L
    private var eligible = false
    fun start(now: Long, atTop: Boolean, downward: Boolean): Boolean {
        if (last < 0L || now - last >= 180L) eligible = atTop && downward
        if (!atTop) eligible = false
        last = now
        return eligible
    }
    fun reset() { last = -1L; eligible = false }
}

private class PullGesture(val control: RefreshControl, val threshold: Float) : NestedScrollConnection {
    var distance by mutableFloatStateOf(0f)
    var wheelSequence by mutableIntStateOf(0)
    var pressed = false
    private val gate = WheelPullGate()
    private var wheelEligible = false
    fun beginPress() {
        pressed = true
        gate.reset()
        wheelEligible = false
        move(0f)
    }
    fun available() = control.child == null && control.atTop && control.enabled && !control.animating
    fun move(value: Float) { distance = value.coerceIn(0f, threshold * 1.4f) }
    fun finish() {
        val trigger = distance >= threshold && available()
        distance = 0f
        if (trigger) control.refresh()
    }
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (pressed || source != NestedScrollSource.UserInput) return Offset.Zero
        wheelEligible = gate.start(android.os.SystemClock.uptimeMillis(),available(),available.y > 0)
        if (!wheelEligible || distance == 0f || available.y >= 0) return Offset.Zero
        val y = maxOf(-distance,available.y)
        move(distance+y)
        wheelSequence++
        return Offset(0f,y)
    }
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (pressed || !wheelEligible || consumed.y != 0f || !available() || source != NestedScrollSource.UserInput || available.y <= 0) return Offset.Zero
        move(distance+available.y)
        wheelSequence++
        return Offset(0f,available.y)
    }
    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!pressed) finish()
        return Velocity.Zero
    }
}
