package ink.tooru.bicobico.content

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.*
import com.pico.spatial.ui.platform.LocalSpatialContainerStateManager
import kotlinx.coroutines.flow.first

// Keep the limit outside the lazy item so a loading indicator or a scroll away cannot reset it.
@Composable
internal fun rememberPageEnd(state: ScrollableState, count: Int, reset: Any? = null) =
    remember(state, count, reset) { PageEnd(state, count) }

internal class PageEnd(private val state: ScrollableState, count: Int) {
    // A changed key prevents the previous layout's visible footer from advancing the new page.
    val key = "pagination-footer-$count"
    private var attempts by mutableIntStateOf(0)

    private fun visible() = when (state) {
        is LazyListState -> state.layoutInfo.visibleItemsInfo.any { it.key == key }
        is LazyGridState -> state.layoutInfo.visibleItemsInfo.any { it.key == key }
        is LazyStaggeredGridState -> state.layoutInfo.visibleItemsInfo.any { it.key == key }
        else -> error("Unsupported paging viewport")
    }

    @Composable
    fun LoadMore(cursor: Any, label: String = "加载更多", load: () -> Unit) {
        if (attempts >= 3) {
            Action(label) {
                attempts = 0
                load()
            }
            return
        }
        val spatial = LocalSpatialContainerStateManager.current
        val currentLoad by rememberUpdatedState(load)
        LaunchedEffect(this, cursor) {
            // Lazy layouts can precompose items that have not yet entered the viewport.
            snapshotFlow {
                (spatial.isOnstage.value || spatial.isFocused.value) && visible()
            }.first { it }
            attempts++
            currentLoad()
        }
        Notice("加载中…")
    }
}
