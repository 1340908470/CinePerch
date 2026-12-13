package ink.tooru.bicobico.content

import android.content.SharedPreferences
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.Text
import ink.tooru.bicobico.R
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.domain.model.*
import ink.tooru.bicobico.ui.SearchScreen
import kotlinx.coroutines.delay
import org.json.JSONArray

@Composable
internal fun SearchPage(account: Account,prefs: SharedPreferences,open: (Clip) -> Unit,initialTerm: String,close: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(SearchKind.VIDEO) }
    var order by remember { mutableStateOf("") }
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    var history by remember(prefs) {
        val saved = runCatching { JSONArray(prefs.getString("searches","[]")) }.getOrNull() ?: JSONArray()
        mutableStateOf(List(saved.length()) { saved.optString(it) })
    }
    var revision by remember { mutableIntStateOf(0) }
    val focus = LocalFocusManager.current
    fun save(items: List<String>) {
        history = items
        prefs.edit().putString("searches",JSONArray(items).toString()).apply()
    }
    fun submit(raw: String) {
        val term = raw.trim().take(100)
        if (term.isBlank()) return
        focus.clearFocus()
        text = term
        query = term
        revision++
        save((listOf(term)+history).distinct().take(18))
    }
    LaunchedEffect(initialTerm) {
        if (initialTerm.isNotBlank()) submit(initialTerm)
    }
    LaunchedEffect(text,query) {
        suggestions = emptyList()
        if (text.isBlank() || query.isNotEmpty()) return@LaunchedEffect
        delay(260)
        try { suggestions = account.suggestions(text) } catch (e: Exception) { e.readable() }
    }
    Column(Modifier.fillMaxSize().padding(start = 32.dp,end = 32.dp,top = 20.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            BackButton { if (query.isNotEmpty() && initialTerm.isEmpty()) query = "" else close() }
            SearchField(value = text,onValueChange = { text = it.take(100); query = "" },onSearch = ::submit,
                placeholder = { Text("搜索视频、番剧、影视、用户或直播") },modifier = Modifier.weight(1f))
            Action("搜索",true,text.isNotBlank()) { submit(text) }
        }
        if (query.isBlank()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (suggestions.isNotEmpty()) {
                    suggestions.forEach { label ->
                        Row(Modifier.fillMaxWidth().target { submit(label) }.padding(12.dp,9.dp)) {
                            Text(label,color = primary,fontSize = 18.sp)
                        }
                    }
                } else if (text.isEmpty()) {
                    if (history.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("搜索历史",Modifier.weight(1f),color = primary,fontSize = 19.sp)
                            Action("清空历史") { save(emptyList()) }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            history.forEach { term -> Action(term) { submit(term) } }
                        }
                    }
                    Text("探索内容",color = primary,fontSize = 19.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("空间视频","科技","旅行","音乐现场","纪录片","国创").forEach { term -> Action(term) { submit(term) } }
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                SearchKind.entries.forEach { tab -> PanelTab(tab.title,kind == tab,Modifier.width(76.dp)) { kind = tab } }
                if (kind == SearchKind.VIDEO) {
                    Spacer(Modifier.width(28.dp))
                    listOf("" to "综合","click" to "播放量","pubdate" to "最新").forEach { (id,name) ->
                        PanelTab(name,order == id,Modifier.width(84.dp)) { order = id }
                    }
                }
            }
            key(query,kind,order,revision) { SearchScreen(account,query,kind,order,open) }
        }
    }
}
