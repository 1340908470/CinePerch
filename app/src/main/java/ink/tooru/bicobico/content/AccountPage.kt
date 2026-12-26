package ink.tooru.bicobico.content

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.platform.resize.SpatialContainerUtils
import androidx.compose.ui.res.painterResource
import ink.tooru.bicobico.R
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.PlayerSize
import kotlinx.coroutines.*

@Composable
private fun QrLogin(account: Account, cancel: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    var status by remember { mutableStateOf("正在获取二维码…") }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        failed = false
        qr = null
        status = "正在获取二维码…"
        try {
            val scan = account.begin()
            qr = withContext(Dispatchers.Default) { qrBitmap(scan.url) }
            status = "请用哔哩哔哩手机客户端扫码"
            val deadline = android.os.SystemClock.elapsedRealtime() + 180000
            while (android.os.SystemClock.elapsedRealtime() < deadline) {
                delay(2500)
                when (account.poll(scan)) {
                    ScanStatus.Waiting -> Unit
                    ScanStatus.Confirm -> { qr = null; status = "已扫码，请在手机上确认登录" }
                    ScanStatus.Expired -> break
                    ScanStatus.Done -> return@LaunchedEffect
                }
            }
            status = "二维码已过期"
        } catch (e: Exception) { status = e.readable() }
        qr = null
        failed = true
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically)) {
        Text("扫码登录", color = primary, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        qr?.let { Image(it.asImageBitmap(), "哔哩哔哩登录二维码", Modifier.size(280.dp)) }
        Text(status, color = primary, fontSize = 21.sp)
        Text("仅在本机保存登录状态，请勿分享二维码", color = secondary, fontSize = 17.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Action("取消", onClick = cancel)
            if (failed) RefreshButton("重新获取二维码") { attempt++ }
        }
    }
}

@Composable
private fun HomePlaybackSettings(account: Account, navigation: HomeNavigation) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val home = navigation.homeSize
    fun resize(size: PlayerSize) = with(density) {
        val sent = SpatialContainerUtils.resizeCurrentWindowContainer(context,
            size.width.dp.roundToPx(),size.height.dp.roundToPx())
        android.util.Log.i("CinePerch","Home fit ${size.width}x${size.height} dp, sent=$sent")
    }
    WindowScale("主窗口",home.height,PlayerSize.HOME.height,home.homeHeightRange(),
        "还原",{ resize(PlayerSize.HOME) }) { resize(PlayerSize.fit(it,home.aspect)) }
    CinemaOptions()
    VerticalGestureSettings()
    Setting("打开播放器时隐藏主窗口",account.autoHideHome,
        hint = "关闭播放器后自动恢复主窗口",change = account::updateAutoHideHome)
    if (!account.autoHideHome) {
        Setting("播放时自动模糊主窗口",account.autoBlurHome,change = account::updateAutoBlurHome)
    }
    AutoClosePlayerSetting()
    Setting("我的页面默认打开播放历史",account.myPageHistory,
        hint = if (account.myPageHistory) "进入「我的」时先显示播放历史" else "进入「我的」时先显示个人空间",
        change = account::updateMyPageHistory)
}

@Composable
internal fun MyPage(account: Account, recent: List<Clip>, feed: Boolean, navigation: HomeNavigation, open: (Clip) -> Unit) {
    val user = account.user
    var about by remember(user?.id, feed) { mutableStateOf(false) }
    var loggingIn by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    if (account.checking) { Notice("正在检查登录状态…"); return }
    LaunchedEffect(account.revision) { loggingIn = false }
    if (loggingIn) { Login(account) { loggingIn = false }; return }
    @Composable
    fun loginPrompt() {
        Column(Modifier.fillMaxSize(),horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp,Alignment.CenterVertically)) {
            Icon(painterResource(R.drawable.ic_person_fill),null,Modifier.size(46.dp),tint = secondary)
            Text("请先登录",color = primary,fontWeight = FontWeight.Bold,fontSize = 23.sp)
            account.problem?.let { Text(it,color = secondary,fontSize = 16.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (account.problem != null) RefreshButton("重试登录") { scope.launch { account.restore() } }
                Action("登录",true) { loggingIn = true }
            }
        }
    }
    if (feed) {
        if (user == null) loginPrompt() else DynamicPage(account,user,open)
        return
    }
    var target by remember(user?.id) {
        mutableStateOf(Destination(if (account.myPageHistory) Shelf.HISTORY else Shelf.PROFILE))
    }
    var back by remember(user?.id) { mutableStateOf<Destination?>(null) }
    var signingOut by remember(user?.id) { mutableStateOf(false) }
    val requiresLogin = user == null && target.shelf != Shelf.SETTINGS && target.shelf != Shelf.LOCAL
    fun select(shelf: Shelf) {
        about = false
        target = Destination(shelf)
        back = null
        signingOut = false
    }
    Row(Modifier.fillMaxSize().padding(24.dp,18.dp),horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.width(222.dp).fillMaxHeight().background(primary.copy(.045f),RoundedCornerShape(26.dp))
            .padding(10.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val selected = target.shelf == Shelf.PROFILE
            Row(Modifier.fillMaxWidth().then(
                if (selected) Modifier.background(selectedSurface,RoundedCornerShape(20.dp))
                else Modifier.target(RoundedCornerShape(20.dp)) { select(Shelf.PROFILE) }
            ).padding(10.dp,14.dp),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (user == null) {
                    Icon(painterResource(R.drawable.ic_person_fill),null,
                        Modifier.size(50.dp).background(primary.copy(.08f),CircleShape).padding(12.dp),tint = secondary)
                } else AsyncImage(user.face,null,Modifier.size(50.dp).clip(CircleShape),contentScale = ContentScale.Crop)
                Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(user?.name ?: "未登录",color = primary,fontWeight = FontWeight.Bold,fontSize = 19.sp,
                        maxLines = 1,overflow = TextOverflow.Ellipsis)
                    Text(if (user == null) "个人空间" else "UID ${user.id}",color = secondary,fontSize = 13.sp,maxLines = 1)
                }
            }
            @Composable fun row(shelf: Shelf,icon: Int) {
                val active = target.shelf == shelf || shelf == Shelf.SETTINGS && target.shelf == Shelf.BLOCKED
                val tint = if (active) pink else primary
                Row(Modifier.fillMaxWidth().height(44.dp)
                    .choiceTarget(active,RoundedCornerShape(20.dp)) { select(shelf) }.padding(horizontal = 14.dp),verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(painterResource(icon),null,Modifier.size(20.dp),tint = tint)
                    Text(shelf.label,Modifier.weight(1f),color = tint,fontSize = 17.sp)
                    if (shelf == Shelf.MESSAGES && account.showBadge && account.unreadCount > 0)
                        Text(if (account.unreadCount > 99) "99+" else account.unreadCount.toString(),color = Color.White,
                            fontSize = 13.sp,modifier = Modifier.background(pink,RoundedCornerShape(14.dp)).padding(7.dp,2.dp))
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(3.dp)) {
                row(Shelf.MESSAGES,R.drawable.ic_message)
                row(Shelf.HISTORY,R.drawable.ic_playback_speed)
                row(Shelf.FAVORITES,R.drawable.ic_star)
                row(Shelf.LATER,R.drawable.ic_list_bulleted)
                row(Shelf.SERIES,R.drawable.ic_film)
                Spacer(Modifier.padding(10.dp,6.dp).fillMaxWidth().height(1.dp).background(primary.copy(.09f)))
                row(Shelf.FOLLOWING,R.drawable.ic_person_fill)
                row(Shelf.FANS,R.drawable.ic_person_fill)
                row(Shelf.LOCAL,R.drawable.ic_player_play)
            }
            row(Shelf.SETTINGS,R.drawable.ic_playback_settings)
        }
        Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (about) {
                AboutPage(account) { about = false }
                return@Column
            }
            if (target.shelf == Shelf.PROFILE && user != null) {
                CreatorPage(account,user.id,null,open)
                return@Column
            }
            var refresh by remember(target) { mutableIntStateOf(0) }
            val control = rememberRefreshControl()
            Row(Modifier.fillMaxWidth().height(52.dp),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                back?.let { parent -> BackButton { target = parent; back = null } }
                Text(target.title,color = primary,fontWeight = FontWeight.Bold,fontSize = 26.sp,
                    modifier = Modifier.weight(1f),maxLines = 1,overflow = TextOverflow.Ellipsis)
                if (target.shelf == Shelf.HISTORY && user != null) {
                    val hint = if (!account.syncProgress) "同步已关闭，新进度仅保存在本机" else account.syncIssue
                    if (hint != null) Text(hint,color = secondary,fontSize = 15.sp,maxLines = 1,
                        modifier = Modifier.widthIn(max = 420.dp),overflow = TextOverflow.Ellipsis)
                }
                if (!requiresLogin && target.shelf != Shelf.SETTINGS) RefreshButton(onClick = control::refresh)
            }
            if (requiresLogin) {
                loginPrompt()
                return@Column
            }
            PullRefresh(enabled = target.shelf != Shelf.SETTINGS,control = control,refresh = { refresh++ }) {
            key(target,if (target.shelf == Shelf.MESSAGES) 0 else refresh) {
            when (target.shelf) {
            Shelf.SETTINGS -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("播放与通知",color = secondary,fontSize = 16.sp)
                Column(Modifier.fillMaxWidth().background(primary.copy(.055f),RoundedCornerShape(22.dp))
                    .padding(18.dp,10.dp)) {
                    val syncIssue = account.syncIssue
                    Setting("同步播放进度",account.syncProgress,
                        hint = when {
                            syncIssue != null -> null
                            account.syncProgress -> "在其他设备上继续播放"
                            else -> "新进度仅保存在本机"
                        },change = account::enableProgress)
                    if (syncIssue != null) Text(syncIssue,Modifier.padding(horizontal = 4.dp),color = pink,fontSize = 14.sp)
                    Spacer(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(primary.copy(.07f)))
                    HomePlaybackSettings(account,navigation)
                    Spacer(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(primary.copy(.07f)))
                    Setting("我的消息角标",account.showBadge,change = account::setBadge)
                }
                Text("隐私",color = secondary,fontSize = 16.sp)
                Row(Modifier.fillMaxWidth().background(primary.copy(.055f),RoundedCornerShape(22.dp)).target(RoundedCornerShape(22.dp)) {
                    back = target
                    target = Destination(Shelf.BLOCKED)
                }.padding(18.dp),verticalAlignment = Alignment.CenterVertically) {
                    Text("黑名单",color = primary,fontSize = 17.sp,modifier = Modifier.weight(1f))
                    SettingHint("管理已拉黑的用户  ›")
                }
                Text("账号",color = secondary,fontSize = 16.sp)
                Row(Modifier.fillMaxWidth().background(primary.copy(.055f),RoundedCornerShape(22.dp)).padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(if (signingOut) "确认退出当前账号？" else user?.name ?: "未登录",color = primary,fontSize = 17.sp)
                        if (user != null && !signingOut) SettingHint(listOf(user.vip,"${user.coins} 硬币")
                            .filter { it.isNotBlank() }.joinToString(" · "))
                    }
                    if (user == null) {
                        Action("登录",true) { loggingIn = true }
                    } else if (signingOut) {
                        Action("取消") { signingOut = false }
                        Action("确认退出",true) { account.logout() }
                    } else {
                        Action("重新登录") { loggingIn = true }
                        Action("退出登录") { signingOut = true }
                    }
                }
                Text("应用",color = secondary,fontSize = 16.sp)
                AboutEntry { about = true }
            }
            Shelf.MESSAGES -> Messages(account, open, refresh) { account.inboxVersion++ }
            Shelf.LOCAL -> LocalGrid(recent, open)
            else -> LibraryContent(account, target, false, open,refreshId = refresh,recent = recent) { back = target; target = it }
            }
            }
            }
        }
    }
}

@Composable
private fun Login(account: Account, cancel: () -> Unit) {
    var sms by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Action("扫码登录", !sms) { sms = false }
            Action("手机验证码", sms) { sms = true }
        }
        if (sms) SmsLogin(account, cancel) else QrLogin(account, cancel)
    }
}

@Composable
private fun LocalGrid(recent: List<Clip>, open: (Clip) -> Unit) {
    val account = LocalAccount.current
    val hidden = account.hidden
    val cards = remember(recent,hidden) {
        recent.filterNot { it.key in hidden || "mid:${it.mid}" in hidden }.distinctBy { it.key }
    }
    if (cards.isEmpty()) Column(Modifier.fillMaxSize().verticalScroll(refreshScroll())) {
        Notice("在这台设备上看过的视频和直播会出现在这里")
    } else LazyVerticalGrid(GridCells.Adaptive(232.dp), state = refreshGrid(), horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        items(cards,key = { it.key }) { c -> CoverCard(c) { open(c) } }
    }
}

@Composable
internal fun LibraryContent(account: Account, target: Destination, videosOnly: Boolean, open: (Clip) -> Unit,
                            filter: PostFilter = PostFilter.ALL, onAuthors: (List<Post>) -> Unit = {},
                            creatorAvatar: String = "", refreshId: Int = 0, recent: List<Clip> = emptyList(), visit: (Destination) -> Unit) {

    val visitUser = LocalCreator.current
    val dynamic = target.shelf == Shelf.FEED || target.shelf == Shelf.SPACE
    val cache = remember(account,target) { if (dynamic) account.dynamicPages.cached(target) else null }
    var entries by remember(target) { mutableStateOf(cache?.entries.orEmpty()) }
    val postIndex = remember(target) { PageIndex<Entry,String> { it.post?.id } }
    var next by remember(target) { mutableStateOf(cache?.next) }
    var request by remember(target,refreshId) { mutableIntStateOf(0) }
    var loading by remember(target,refreshId) { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(target,refreshId,request) {
        loading = true
        error = null
        message = null
        val cursor = if (request == 0) null else next
        suspend fun fetch(): Page = if (dynamic) {
            account.dynamicPages.load(target,cursor,refreshId > 0 || request > 0) { account.library(target,cursor) }
        } else account.library(target,cursor)
        try {
            val page = if (!dynamic || target.shelf == Shelf.SPACE && entries.isNotEmpty()) fetch() else loadFeedWithRetry({ limit ->
                if (entries.isEmpty()) entries = limit.preview?.entries.orEmpty()
                val reason = if (limit.localWait) "上次请求返回 ${limit.code}" else limit.reason
                val hint = if (entries.isEmpty()) reason else "$reason，正在显示已有内容"
                var remaining = limit.waitMs
                while (remaining > 0) {
                    message = "$hint，${(remaining+999)/1000} 秒后自动重试"
                    val step = minOf(remaining,1000L)
                    delay(step)
                    remaining -= step
                }
                message = null
            },::fetch)
            message = page.notice
            val previous = if (cursor == null) emptyList() else entries
            entries = when (target.shelf) {
                Shelf.SPACE -> mergeSpace(previous + page.entries)
                Shelf.FEED -> postIndex.append(previous,page.entries)
                else -> if (cursor == null) page.entries else entries + page.entries
            }
            if (target.shelf == Shelf.FEED) onAuthors(page.entries.mapNotNull { it.post })
            next = page.next
            if (dynamic) {
                Diagnostics.record(if (cursor == null) AppEvent.FEED_READY else AppEvent.FEED_APPEND)
                if (next == null) Diagnostics.record(AppEvent.FEED_END)
            }
        } catch (e: Exception) {
            error = e.readable()
            if (e is FeedLimited && entries.isEmpty()) entries = e.preview?.entries.orEmpty()
            message = when {
                !dynamic || entries.isEmpty() -> null
                e is FeedLimited -> "${e.reason}，已保留列表，请稍后刷新"
                cursor == null -> "更新失败，已保留上次的动态"
                else -> null
            }
            if (cursor == null && entries.isEmpty()) next = null
            if (cursor == null && dynamic && entries.isNotEmpty()) error = null
        } finally { loading = false }
    }
    if (!videosOnly && (target.shelf == Shelf.FEED || target.shelf == Shelf.SPACE)) {
        val cards = remember(entries,creatorAvatar) {
            if (creatorAvatar.isBlank()) entries else entries.map { entry ->
                val post = entry.post
                if (post != null && post.avatar.isBlank()) entry.copy(post = post.copy(avatar = creatorAvatar)) else entry
            }
        }
        Column(Modifier.fillMaxSize()) {
            message?.let { Text(it,Modifier.padding(10.dp,6.dp),color = secondary,fontSize = 15.sp) }
            Box(Modifier.weight(1f)) {
                if (cards.isEmpty() && loading && message != null) return@Box
                PostFeed(account,cards,loading,error,next,target.shelf == Shelf.SPACE,filter,refreshId,open) {
                    if (!loading) {
                        loading = true
                        request++
                    }
                }
            }
        }
        return
    }
    val scope = rememberCoroutineScope()
    var removing by remember { mutableLongStateOf(0L) }
    var confirming by remember { mutableLongStateOf(0L) }
    var actionError by remember { mutableStateOf("") }
    // Merge for display only. The next cursor and the accumulated pages always refer to the server.
    val display = if (target.shelf == Shelf.HISTORY) remember(entries,recent) { mergeViewingHistory(entries,recent) }
        else entries
    val hidden = account.hidden
    val later = if (target.shelf == Shelf.LATER) account.watchLaterIds else null
    val visible = remember(display,hidden,videosOnly,later) {
        display.filter { entry ->
            if (entry.clip == null) !videosOnly
            else if (later != null) entry.clip.aid in later
            else entry.clip.key !in hidden && "mid:${entry.clip.mid}" !in hidden
        }
    }
    val grid = refreshGrid()
    val end = rememberPageEnd(grid, visible.size, refreshId)
    LazyVerticalGrid(GridCells.Adaptive(if (target.shelf == Shelf.SERIES) 156.dp else 232.dp), state = grid, verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        items(visible,contentType = { it.clip != null }) { item ->
            if (item.clip != null) CoverCard(item.clip) { open(item.clip) }
            else Column(Modifier.fillMaxWidth().semantics {
                if (item.destination?.shelf == Shelf.SPACE) contentDescription = "打开用户主页 ${item.title}"
            }.target {
                item.destination?.let { if (it.shelf == Shelf.SPACE) visitUser(it.id) else visit(it) }
            }.padding(10.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                val person = target.shelf in listOf(Shelf.FANS,Shelf.FOLLOWING,Shelf.BLOCKED)
                if (item.image.isNotBlank()) ListImage(item.image,
                    if (person) Modifier.size(70.dp).clip(CircleShape) else Modifier.fillMaxWidth()
                        .aspectRatio(16f / 9).clip(RoundedCornerShape(18.dp)), if (person) 160 else 640)
                Text(item.title, fontSize = 19.sp, color = primary, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(item.subtitle, fontSize = 16.sp, color = secondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (target.shelf == Shelf.BLOCKED && item.destination != null) {
                    val mid = item.destination.id
                    if (confirming == mid) {
                        if (actionError.isNotEmpty()) Text(actionError,color = pink,fontSize = 15.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Action("取消",enabled = removing == 0L) { confirming = 0 }
                            Action("确认移出",true,removing == 0L) {
                                removing = mid
                                scope.launch {
                                    try {
                                        account.relation(mid,6)
                                        entries = entries.filterNot { it.destination?.id == mid }
                                        confirming = 0
                                    } catch (e: Exception) { actionError = e.readable() }
                                    finally { removing = 0 }
                                }
                            }
                        }
                    } else Action("移出黑名单",enabled = removing == 0L) { confirming = mid; actionError = "" }
                }
            }
        }
        item(key = end.key, span = { GridItemSpan(maxLineSpan) }) {
            when {
                loading -> Notice("正在加载…")
                error != null -> Notice(error!!) { request++ }
                next != null -> end.LoadMore(request, if (videosOnly && visible.isEmpty()) "继续查找视频" else "加载更多") {
                    loading = true
                    request++
                }
                entries.isEmpty() && target.shelf == Shelf.SPACE -> Notice("还没有动态")
                videosOnly && entries.none { it.clip != null } -> Notice("已加载的动态中没有视频")
                visible.isEmpty() -> Notice("暂无内容")
            }
        }
    }
}
