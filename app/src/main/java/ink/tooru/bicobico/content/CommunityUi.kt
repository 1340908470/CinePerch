package ink.tooru.bicobico.content

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.foundation.tooltip
import androidx.compose.ui.res.painterResource
import ink.tooru.bicobico.R
import ink.tooru.bicobico.data.*
import kotlinx.coroutines.launch

internal val LocalAccount = staticCompositionLocalOf<Account> { error("Missing account") }
internal val LocalSpaceOwner = compositionLocalOf { 0L }
internal fun canVisitCreator(mid: Long, owner: Long) = mid > 0L && mid != owner
internal val LocalCreator = staticCompositionLocalOf<(Long) -> Unit> { error("Missing navigation") }

internal val LocalOpening = staticCompositionLocalOf<androidx.compose.runtime.State<String?>> { error("Missing navigation") }

@Composable
internal fun CommunityScope(account: Account, opening: androidx.compose.runtime.State<String?>, visit: (Long) -> Unit, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalOpening provides opening, LocalAccount provides account, LocalCreator provides visit, content = content)
}

@Composable
internal fun Modifier.cardAuthor(mid: Long): Modifier =
    if (LocalAccount.current.clickableAuthors) author(mid) else this

@Composable
internal fun Modifier.author(mid: Long): Modifier {
    val visit = LocalCreator.current
    return if (!canVisitCreator(mid,LocalSpaceOwner.current)) this else heightIn(min = 30.dp).textTarget { visit(mid) }
}

@Composable
internal fun Modifier.avatarTarget(mid: Long): Modifier {
    val visit = LocalCreator.current
    return if (!canVisitCreator(mid,LocalSpaceOwner.current)) this else target(CircleShape) { visit(mid) }
}

@Composable
internal fun BackButton(click: () -> Unit) = Tool(R.drawable.ic_arrow_left, "返回", click = click)

@Composable
internal fun MoreMenu(clip: Clip?, remove: (() -> Unit)? = null, post: Post? = null) {
    val account = LocalAccount.current
    val key = if (post != null) "post:${post.id}" else requireNotNull(clip).key
    var open by remember(key) { mutableStateOf(false) }
    Box {
        val label = when { post != null -> "动态更多"; clip?.live == true -> "直播更多"; clip?.cinema == true -> "影视更多"; else -> "视频更多" }
        Icon(painterResource(R.drawable.ic_ellipsis),label,
            Modifier.size(38.dp).tooltip(text = label).target(CircleShape) { open = !open }.padding(9.dp),
            tint = if (open) pink else primary)
        if (open) PanelMenu(onDismissRequest = { open = false }) {
            MenuActions(clip,post?.mid ?: clip?.mid ?: 0,
                close = { open = false },
                remove = remove,post = post)
        }
    }
}

@Composable
private fun MenuActions(clip: Clip?, mid: Long, close: () -> Unit,
                        remove: (() -> Unit)?, post: Post?) {
    val account = LocalAccount.current
    val owner = LocalSpaceOwner.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    if (sharing) {
        MenuCardPreview(post?.cardClip ?: requireNotNull(clip),post) { sharing = false }
        return
    }
    fun runAction(success: String, complete: () -> Unit = {}, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block(); status = success; complete() }
            catch (e: Exception) { status = e.readable() }
            finally { busy = false; confirm = "" }
        }
    }
    Column(Modifier.width(236.dp).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when {
            busy -> Notice("正在处理…")
            confirm.isNotEmpty() -> {
                Text(when (confirm) {
                    "同步" -> "将本机进度写入 B 站观看历史，可能覆盖其他设备的进度。"
                    "拉黑" -> "拉黑后将屏蔽这位用户，是否继续？"
                    else -> "从稍后再看中移除此视频？"
                },
                    fontSize = 17.sp, color = primary)
                Action("确认$confirm",modifier = Modifier.fillMaxWidth()) {
                    if (confirm == "同步") runAction("已提交，请刷新观看历史", { submitted = true }) {
                        account.progress.uploadLocal(requireNotNull(clip))
                    }
                    else if (confirm == "拉黑") runAction("已拉黑", { close() }) { account.relation(mid,5) }
                    else runAction("已移除", { close(); remove?.invoke() }) { account.later(requireNotNull(clip).aid,true) }
                }
                PopupFooter("取消") { confirm = "" }
            }
            else -> {
                if (status.isNotEmpty()) Text(status, color = pink, fontSize = 16.sp)
                if (post != null || !clip?.cardId.isNullOrBlank()) {
                    val kind = if (post != null && !post.submission) "动态" else clip?.cardKind ?: "投稿"
                    PopupAction("${kind}分享卡",R.drawable.ic_share_card,featured = true) { sharing = true }
                }
                if (account.user != null && account.syncProgress && clip?.canUploadHistory() == true &&
                    !submitted) {
                    PopupAction("同步这条到 B 站",R.drawable.ic_refresh) { confirm = "同步" }
                }
                if (clip != null && !clip.live && clip.aid > 0 && clip.episode == 0L) {
                    if (remove != null) PopupAction("从稍后再看移除",R.drawable.ic_minus_circle) { confirm = "移除" }
                    else PopupAction("稍后再看",R.drawable.ic_history) { runAction("已加入稍后再看") { account.later(clip.aid,false) } }
                }
                if (post?.original != null && canVisitCreator(post.original.mid,owner)) PopupAction("查看原作者主页",R.drawable.ic_person_fill,onClick = withCreator(post.original.mid,close))
                if (mid > 0 && mid != account.user?.id) {
                    if (mid != owner) PopupAction("查看用户主页",R.drawable.ic_person_fill,onClick = withCreator(mid,close))
                    PopupAction("拉黑",R.drawable.ic_block) { confirm = "拉黑" }
                }
                if (clip?.recommendationTrack != null && clip.aid > 0 && mid > 0 && mid != account.user?.id) {
                    PopupAction("不感兴趣",R.drawable.ic_minus_circle) { runAction("已反馈",close) { account.dislike(clip,1) } }
                    PopupAction("不再推荐该 UP 主",R.drawable.ic_block) { runAction("已反馈",close) { account.dislike(clip,4) } }
                }
                PopupFooter("收起") { close() }
            }
        }
    }
}

@Composable private fun withCreator(mid: Long, close: () -> Unit): () -> Unit {
    val visit = LocalCreator.current
    return { close(); visit(mid) }
}

@Composable
internal fun CreatorPage(account: Account, mid: Long, back: (() -> Unit)?, open: (Clip) -> Unit) {
    CompositionLocalProvider(LocalSpaceOwner provides mid) {
        CreatorContent(account,mid,back,open)
    }
}

@Composable
private fun CreatorContent(account: Account, mid: Long, back: (() -> Unit)?, open: (Clip) -> Unit) {
    val control = rememberRefreshControl()
    var revision by remember { mutableIntStateOf(0) }
    var card by remember { mutableStateOf<CreatorCard?>(null) }
    if (back != null) WindowName("用户主页",card?.name.orEmpty())
    var problem by remember { mutableStateOf("") }
    var section by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(revision) {
        problem = ""
        try { card = account.creator(mid) } catch (e: Exception) { problem = e.readable() }
    }
    Column(Modifier.fillMaxSize().then(if (back == null) Modifier else Modifier
        .clip(RoundedCornerShape(32.dp)).windowMaterial().padding(26.dp,18.dp)), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val c = card
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(primary.copy(.055f))) {
            if (!c?.banner.isNullOrBlank()) AsyncImage(c?.banner,null,Modifier.matchParentSize(),contentScale = ContentScale.Crop)
            Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(.77f),
                Color.Black.copy(.66f),Color.Black.copy(.52f)))))
            Row(Modifier.fillMaxWidth().padding(20.dp,18.dp),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            if (back != null) Box(Modifier.background(panelBacking,CircleShape)) { BackButton(back) }
            if (c != null) AsyncImage(c.avatar,c.name,Modifier.size(88.dp).background(Color.White,CircleShape)
                .padding(3.dp).clip(CircleShape),contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(c?.name ?: "用户主页",fontSize = 25.sp,fontWeight = FontWeight.Bold,color = Color.White,
                        maxLines = 1,overflow = TextOverflow.Ellipsis,modifier = Modifier.weight(1f,false))
                    if (c != null && c.level > 0) Text("LV${c.level}",color = Color.White,fontSize = 13.sp,
                        modifier = Modifier.background(levelColor(c.level),RoundedCornerShape(5.dp)).padding(5.dp,2.dp))
                }
                if (c != null) {
                    Text("${countLabel(c.follows)} 关注     ${countLabel(c.fans)} 粉丝     ${countLabel(c.likes)} 获赞     ${countLabel(c.videos)} 投稿",
                        color = Color.White,fontSize = 16.sp)
                    if (c.verified.isNotBlank()) Text(c.verified,color = Color.White.copy(.93f),fontSize = 15.sp,maxLines = 1)
                    if (c.signature.isNotBlank()) Text(c.signature,maxLines = 2,overflow = TextOverflow.Ellipsis,
                        color = Color.White.copy(.82f),fontSize = 15.sp)
                }
                if (problem.isNotBlank()) Text(problem,color = Color.White)
            }
            if (c != null && account.user != null && account.user?.id != mid)
                Action(if (c.following) "取消关注" else "关注", !c.following, !pending) {
                    pending = true
                    scope.launch {
                        try { account.relation(mid,if (c.following) 2 else 1); revision++ }
                        catch (e: Exception) { problem = e.readable() }
                        finally { pending = false }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().height(44.dp),verticalAlignment = Alignment.CenterVertically) {
            listOf("动态","投稿","代表作").forEachIndexed { i,name ->
                PanelTab(name,section == i,Modifier.width(96.dp)) { if (section == i) control.reselect() else section = i }
            }
            Spacer(Modifier.weight(1f))
            RefreshButton(onClick = control::refresh)
        }
        PullRefresh(control = control, refresh = { revision++ }) {
            key(mid,section,if (section == 0) 0 else revision) {
                if (section == 2) Featured(account,mid,open)
                else if (section == 1) Contributions(account,mid,open)
                else LibraryContent(account, Destination(Shelf.SPACE,mid),false,open,creatorAvatar = c?.avatar.orEmpty(),refreshId = revision) {}
            }
        }
    }
}

@Composable
private fun Featured(account: Account, mid: Long, open: (Clip) -> Unit) {
    var items by remember { mutableStateOf(emptyList<Clip>()) }
    var state by remember { mutableStateOf("正在加载…") }
    LaunchedEffect(mid) {
        try {
            val top = try { video(account.read("/x/space/top/arc?vmid=$mid")) }
                catch (e: Exception) { e.readable(); null }
            val works = account.read("/x/space/masterpiece?vmid=$mid").optJSONArray("items").objects()
            items = (listOfNotNull(top) + works.mapNotNull(::video)).distinctBy { it.key }
            state = "这位用户还没有设置代表作"
        } catch (e: Exception) { state = e.readable() }
    }
    if (items.isEmpty()) Column(Modifier.fillMaxSize().verticalScroll(refreshScroll())) { Notice(state) }
    else LazyVerticalGrid(GridCells.Adaptive(230.dp),state = refreshGrid(),horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        items(items.filterNot { it.key in account.hidden },key = { it.key }) { clip -> CoverCard(clip) { open(clip) } }
    }
}

@Composable
private fun Contributions(account: Account,mid: Long,open: (Clip) -> Unit) {
    var order by remember { mutableStateOf("pubdate") }
    Column(Modifier.fillMaxSize(),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PanelTab("最新发布",order == "pubdate",Modifier.width(100.dp)) { order = "pubdate" }
            PanelTab("最多播放",order == "click",Modifier.width(100.dp)) { order = "click" }
        }
        key(order) {
            var page by remember { mutableIntStateOf(1) }
            var clips by remember { mutableStateOf(emptyList<Clip>()) }
            val pageIndex = remember { PageIndex<Clip,String> { it.key } }
            var loading by remember { mutableStateOf(true) }
            var more by remember { mutableStateOf(false) }
            var problem by remember { mutableStateOf("") }
            var retry by remember { mutableIntStateOf(0) }
            LaunchedEffect(page,retry) {
                loading = true
                problem = ""
                try {
                    val incoming = account.contributions(mid,page,order)
                    clips = pageIndex.append(clips,incoming)
                    more = incoming.size >= 30
                } catch (e: Exception) { problem = e.readable() }
                finally { loading = false }
            }
            if (problem.isNotBlank() && clips.isEmpty()) {
                Text("投稿列表暂不可用，以下展示视频动态",color = secondary,fontSize = 15.sp)
                LibraryContent(account,Destination(Shelf.SPACE,mid),true,open) {}
            } else {
                val hidden = account.hidden
                val visible = remember(clips,hidden) { if (hidden.isEmpty()) clips else clips.filterNot { it.key in hidden } }
                val grid = refreshGrid()
                val end = rememberPageEnd(grid, visible.size)
                LazyVerticalGrid(GridCells.Adaptive(215.dp),state = grid,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(visible,key = { it.key },contentType = { "video" }) { clip ->
                        CoverCard(clip) { open(clip) }
                    }
                    item(key = end.key, span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        when {
                            loading -> Notice("正在加载投稿…")
                            problem.isNotBlank() -> Notice(problem) { retry++ }
                            more -> end.LoadMore(page) { loading = true; page++ }
                            visible.isEmpty() -> Notice("还没有公开投稿")
                        }
                    }
                }
            }
        }
    }
}
