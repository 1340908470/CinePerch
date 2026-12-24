package ink.tooru.bicobico.ui

import android.content.SharedPreferences
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.Text
import ink.tooru.bicobico.R
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.domain.model.*
import ink.tooru.bicobico.content.*
import ink.tooru.bicobico.assistant.AssistantBridge
import ink.tooru.bicobico.assistant.visibleTo
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.json.JSONArray

@Composable
internal fun SearchScreen(account: Account,query: String,kind: SearchKind,order: String,open: (Clip) -> Unit) {
    val visit = LocalCreator.current
    val vm: SearchViewModel = viewModel(factory = SearchViewModel.factory(account))
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(query,kind,order) { vm.handle(SearchEvent.Submit(query,kind,order)) }
    DisposableEffect(vm) { onDispose { vm.handle(SearchEvent.Close) } }
    val (entries,more,loading,error) = state
    val hidden = account.hidden
    val visible = remember(entries,hidden) { entries.visibleTo(hidden) }
    DisposableEffect(vm,query,kind,order,state,hidden) {
        val rendered = state
        val read = {
            if (vm.state.value === rendered && !(loading && rendered.page == 1) && account.hidden == hidden)
                visible else emptyList()
        }
        AssistantBridge.results = read
        onDispose { if (AssistantBridge.results === read) AssistantBridge.results = null }
    }
    PullRefresh(enabled = !loading,refreshing = loading && state.page == 1 && entries.isNotEmpty(),refresh = { vm.handle(SearchEvent.Refresh) }) {
        val grid = refreshGrid()
        val end = rememberPageEnd(grid, visible.size, loading && state.page == 1)
        LazyVerticalGrid(GridCells.Adaptive(when(kind) {
            SearchKind.USER -> 310.dp
            SearchKind.FILM,SearchKind.SERIES -> 152.dp
            else -> 230.dp
        }),state = grid,horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),contentPadding = PaddingValues(bottom = 30.dp)) {
            itemsIndexed(visible,key = { _,hit -> hit.key },contentType = { _,hit -> hit.clip != null }) { index,hit ->
                if (hit.clip != null) CoverCard(hit.clip,"第${index+1}个搜索结果，${hit.clip.playbackLabel()}") {
                    open(hit.clip)
                } else Row(Modifier.fillMaxWidth().background(primary.copy(.05f),RoundedCornerShape(18.dp))
                    .target { visit(hit.mid) }.padding(15.dp),verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ListImage(hit.face,Modifier.size(62.dp).clip(CircleShape),160)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(hit.name,color = primary,fontSize = 18.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
                        Text(hit.label,color = secondary,fontSize = 14.sp)
                    }
                }
            }
            item(key = end.key, span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth(),contentAlignment = Alignment.Center) {
                    when {
                        loading -> Notice("正在查找…")
                        error.isNotBlank() -> Notice(error) { vm.handle(SearchEvent.Retry) }
                        more -> end.LoadMore(state.page) { vm.handle(SearchEvent.More) }
                        visible.isEmpty() -> Notice("没有找到相关内容")
                    }
                }
            }
        }
    }
}
