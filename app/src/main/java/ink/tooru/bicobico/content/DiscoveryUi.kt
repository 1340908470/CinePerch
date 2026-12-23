package ink.tooru.bicobico.content

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.menu.Menu
import ink.tooru.bicobico.data.*

@Composable
internal fun CinemaTabs(current: CinemaCategory, modifier: Modifier, select: (CinemaCategory) -> Unit) {
    Row(modifier.horizontalScroll(rememberScrollState())) {
        CinemaCategory.entries.forEach { category ->
            PanelTab(category.label,current == category,Modifier.width(if (category == CinemaCategory.FOLLOW) 110.dp else 92.dp)) {
                if (current != category) select(category)
            }
        }
    }
}

@Composable
internal fun LiveTabs(groups: Set<String>, current: String, modifier: Modifier, select: (String) -> Unit) {
    val categories = groups.filter { it != LIVE_HOME && it != LIVE_FOLLOWED }
    val primaryTabs = listOf(LIVE_HOME,LIVE_FOLLOWED) + categories.take(4)
    Row(modifier.horizontalScroll(rememberScrollState()),verticalAlignment = Alignment.CenterVertically) {
        primaryTabs.forEach { name ->
            PanelTab(name,current == name,Modifier.widthIn(min = 80.dp).padding(horizontal = 8.dp)) {
                if (current != name) select(name)
            }
        }
        if (categories.size > 4) DiscoveryMenu(if (current in primaryTabs) "全部分区" else current,
            current !in primaryTabs,categories.map { FilterOption(it,it) },current) { if (it != current) select(it) }
    }
}

@Composable
internal fun LiveFollowing(clips: List<Clip>,open: (Clip) -> Unit) {
    if (clips.isEmpty()) return
    LazyRow(Modifier.fillMaxWidth().padding(bottom = 6.dp),verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("关注开播",color = secondary,fontSize = 16.sp) }
        items(clips,key = { it.room }) { clip ->
            Row(Modifier.background(primary.copy(.06f),CircleShape).playbackTarget(clip,CircleShape) { open(clip) }
                .padding(6.dp,5.dp,14.dp,5.dp),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AsyncImage(clip.face,null,Modifier.size(36.dp).clip(CircleShape),contentScale = ContentScale.Crop)
                Text(clip.author,Modifier.widthIn(max = 122.dp),maxLines = 1,overflow = TextOverflow.Ellipsis,
                    color = primary,fontSize = 15.sp)
            }
        }
    }
}

@Composable
internal fun CinemaFilters(account: Account,category: CinemaCategory,selected: Map<String,String>,
                           refresh: Int, apply: (Map<String,String>) -> Unit) {
    var filters by remember(account,category) { mutableStateOf<List<CinemaFilter>>(emptyList()) }
    LaunchedEffect(account,category,refresh) {
        if (filters.isEmpty()) try {
            filters = cinemaFilters(account.read("/pgc/season/index/condition?index_type=${category.index}&type=0"))
        } catch (e: Exception) { e.readable() }
    }
    val fallback = CinemaFilter("order","排序",listOf(FilterOption("2","最多播放"),FilterOption("0","最近更新"),
        FilterOption("4","最高评分")))
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),verticalAlignment = Alignment.CenterVertically) {
        filters.ifEmpty { listOf(fallback) }.forEach { filter ->
            val default = if (filter.field == "order") "2" else "-1"
            val id = selected[filter.field] ?: default
            val label = filter.values.firstOrNull { it.id == id }?.label ?: filter.label
            key(category,filter.field) {
                DiscoveryMenu(label,id != default,filter.values,id) { value ->
                    if (id != value) apply(if (value == default) selected - filter.field else selected + (filter.field to value))
                }
            }
        }
        if (selected.isNotEmpty()) Action("重置") { apply(emptyMap()) }
    }
}

@Composable
private fun DiscoveryMenu(label: String, active: Boolean, values: List<FilterOption>, id: String, select: (String) -> Unit) {
    var opened by remember { mutableStateOf(false) }
    Box {
        Action(label,active || opened,trailingIcon = {
            DropdownArrow(opened,if (active || opened) pink else primary)
        }) { opened = true }
        if (opened) Menu(onDismissRequest = { opened = false }) {
            Column(Modifier.width(204.dp).heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                values.forEach { option ->
                    Choice(option.label,option.id == id) { opened = false; select(option.id) }
                }
            }
        }
    }
}
