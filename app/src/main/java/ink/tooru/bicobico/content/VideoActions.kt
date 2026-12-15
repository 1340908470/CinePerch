package ink.tooru.bicobico.content

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.menu.Menu
import com.pico.spatial.ui.foundation.tooltip
import ink.tooru.bicobico.R
import ink.tooru.bicobico.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// Keep pending submissions alive when the introduction scrolls out of the lazy list.
internal class VideoActions(private val account: Account,private val aid: Long,private val scope: CoroutineScope) {
    var relation by mutableStateOf<VideoRelation?>(null)
        private set
    var before by mutableStateOf<VideoRelation?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
    var previewCard by mutableStateOf(false)
    var uncertain by mutableStateOf(false)
        private set

    suspend fun refresh() {
        if (busy || account.user == null || aid <= 0) return
        busy = true
        try {
            val fresh = account.videoRelation(aid)
            before = fresh
            relation = fresh
            message = ""
            uncertain = false
        } catch (e: Exception) { message = e.readable(); uncertain = true }
        finally { busy = false }
    }

    fun retry() { scope.launch { refresh() } }

    private fun change(success: String, block: suspend (VideoRelation) -> VideoRelation) {
        val old = relation ?: return
        if (busy || uncertain) return
        busy = true
        message = ""
        scope.launch {
            try {
                relation = block(old)
                message = success
            } catch (e: Exception) {
                message = e.readable()
                // Never retry a possibly successful write, especially a coin transaction.
                uncertain = true
            } finally { busy = false }
        }
    }
    fun like() = change(if (relation?.liked == true) "已取消点赞" else "已点赞") { old ->
        account.submit("/x/web-interface/archive/like",videoLikeFields(aid,!old.liked))
        old.copy(liked = !old.liked)
    }
    fun coin(amount: Int,limit: Int) = change("已投 $amount 枚硬币") { old ->
        account.submit("/x/web-interface/coin/add",coinFields(aid,amount,limit-old.coins))
        old.copy(coins = old.coins+amount)
    }
    fun collect(original: Set<Long>,chosen: Set<Long>) = change("收藏夹已更新") { old ->
        account.submit("/x/v3/fav/resource/deal",folderFields(aid,original,chosen))
        old.copy(favorite = chosen.isNotEmpty())
    }
}

@Composable
internal fun rememberVideoActions(clip: Clip,reload: Int): VideoActions {
    val account = LocalAccount.current
    val scope = rememberCoroutineScope()
    val state = remember(account.revision,clip.aid) { VideoActions(account,clip.aid,scope) }
    LaunchedEffect(state,reload) { if (!clip.live) state.refresh() }
    return state
}

private enum class Choice { COIN, FOLDERS, SHARE }

@Composable
internal fun VideoActionBar(clip: Clip, data: VideoInfo?,state: VideoActions) {
    val context = LocalContext.current
    val account = LocalAccount.current
    var menu by remember(state) { mutableStateOf<Choice?>(null) }
    val rel = state.relation
    val before = state.before
    val limit = data?.coinLimit ?: 2
    fun delta(now: Boolean?,was: Boolean?) = (if (now == true) 1 else 0)-(if (was == true) 1 else 0)
    fun choose(choice: Choice?) {
        state.message = ""
        when {
            choice == Choice.SHARE -> menu = choice
            account.user == null -> state.message = "请先在「我的」登录"
            state.busy -> return
            state.uncertain || rel == null -> state.retry()
            choice == null -> state.like()
            choice == Choice.COIN && rel.coins >= limit -> state.message = "已达到本视频投币上限"
            else -> menu = choice
        }
    }
    @Composable fun RowScope.item(icon: Int,label: String,count: Long?,active: Boolean,choice: Choice?) {
        val color = if (active) pink else primary
        Box(Modifier.weight(1f)) {
            Column(Modifier.fillMaxWidth().heightIn(min = 54.dp).tooltip(text = label)
                .semantics { selected = active; contentDescription = label }
                .target(RoundedCornerShape(15.dp)) { choose(choice) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(painterResource(icon),null,Modifier.size(23.dp),tint = color)
                Text(count?.let { countLabel(it.coerceAtLeast(0)) } ?: label,color = color,
                    fontSize = 14.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
            if (choice != null && choice == menu) Menu(positionProvider = panelMenuPosition(), onDismissRequest = { menu = null }) {
                Column(Modifier.width(if (choice == Choice.SHARE) 212.dp else 246.dp).padding(9.dp),
                    verticalArrangement = Arrangement.spacedBy(if (choice == Choice.SHARE) 2.dp else 8.dp)) {
                    when (choice) {
                        Choice.COIN -> {
                            var amount by remember { mutableIntStateOf(1) }
                            val remaining = limit-(rel?.coins ?: 0)
                            Text("投币支持 UP 主",color = primary,fontSize = 18.sp)
                            Text("投出后无法撤回",color = secondary,fontSize = 15.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (n in 1..remaining) Action("$n 枚",amount == n) { amount = n }
                            }
                            Action("确认投 $amount 枚",true,amount <= remaining,Modifier.fillMaxWidth()) {
                                menu = null
                                state.coin(amount,limit)
                            }
                        }
                        Choice.FOLDERS -> FolderPicker(account,clip.aid) { original,chosen ->
                            menu = null
                            state.collect(original,chosen)
                        }
                        Choice.SHARE -> {
                            val link = clip.page
                            PopupAction("${clip.cardKind}分享卡",R.drawable.ic_share_card,featured = true) {
                                menu = null
                                state.previewCard = true
                            }
                            PopupAction("复制链接",R.drawable.ic_copy) {
                                state.message = try {
                                    val clipboard = requireNotNull(context.getSystemService(ClipboardManager::class.java))
                                    clipboard.setPrimaryClip(ClipData.newPlainText(clip.title,link))
                                    "已复制链接"
                                } catch (_: Exception) { "系统剪贴板不可用" }
                                menu = null
                            }
                            PopupAction("分享链接",R.drawable.ic_share) {
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_TEXT,clip.title+"\n"+link)
                                try {
                                    context.startActivity(Intent.createChooser(send,"分享${clip.cardKind}")
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                } catch (_: Exception) { state.message = "此设备暂不支持系统分享，请复制链接" }
                                menu = null
                            }
                        }
                    }
                    if (choice == Choice.SHARE) PopupFooter("取消") { menu = null }
                    else Action("取消",modifier = Modifier.fillMaxWidth()) { menu = null }
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().background(primary.copy(.045f),RoundedCornerShape(17.dp)).padding(3.dp)) {
        if (clip.aid > 0 && !clip.live) {
            item(if (rel?.liked == true) R.drawable.ic_thumb_up_fill else R.drawable.ic_thumb_up,
                if (rel?.liked == true) "取消视频点赞" else "点赞视频",data?.likes?.plus(delta(rel?.liked,before?.liked)),rel?.liked == true,null)
            item(R.drawable.ic_coin,"投币",data?.coins?.plus((rel?.coins ?: 0)-(before?.coins ?: 0)),(rel?.coins ?: 0)>0,Choice.COIN)
            item(if (rel?.favorite == true) R.drawable.ic_star_fill else R.drawable.ic_star,"收藏",
                data?.favorites?.plus(delta(rel?.favorite,before?.favorite)),rel?.favorite == true,Choice.FOLDERS)
        }
        item(R.drawable.ic_share,"分享",data?.shares,false,Choice.SHARE)
    }
    if (state.uncertain || state.message.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
        Text(state.message,Modifier.weight(1f),color = secondary,fontSize = 14.sp)
        if (state.uncertain) RefreshButton("重新获取互动状态",!state.busy) { state.retry() }
    }
}

@Composable
private fun FolderPicker(account: Account,aid: Long,save: (Set<Long>,Set<Long>) -> Unit) {
    var folders by remember { mutableStateOf<List<VideoFolder>?>(null) }
    var chosen by remember { mutableStateOf(emptySet<Long>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(aid,retry) {
        error = null
        try {
            val loaded = account.videoFolders(aid)
            chosen = loaded.filter { it.chosen }.map { it.id }.toSet()
            folders = loaded
        } catch (e: Exception) { error = e.readable() }
    }
    Text("选择收藏夹",color = primary,fontSize = 18.sp)
    val ready = folders
    when {
        error != null -> Notice(requireNotNull(error)) { retry++ }
        ready == null -> Notice("正在读取收藏夹…")
        ready.isEmpty() -> Notice("暂无可用收藏夹")
        else -> {
            val original = ready.filter { it.chosen }.map { it.id }.toSet()
            Column(Modifier.heightIn(max = 184.dp).verticalScroll(rememberScrollState())) {
                ready.forEach { folder ->
                    val enabled = folder.id in chosen
                    Row(Modifier.fillMaxWidth().heightIn(min = 42.dp).semantics { selected = enabled }
                        .choiceTarget(enabled,RoundedCornerShape(12.dp)) { chosen = if (enabled) chosen-folder.id else chosen+folder.id }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(painterResource(if (enabled) R.drawable.ic_star_fill else R.drawable.ic_star),
                            null,Modifier.size(20.dp),tint = if (enabled) pink else secondary)
                        Text(folder.title,Modifier.weight(1f),maxLines = 2,overflow = TextOverflow.Ellipsis,
                            color = primary,fontSize = 16.sp)
                    }
                }
            }
            Action("保存",true,chosen != original,Modifier.fillMaxWidth()) { save(original,chosen) }
        }
    }
}
