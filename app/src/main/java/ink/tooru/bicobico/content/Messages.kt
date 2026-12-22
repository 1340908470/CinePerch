package ink.tooru.bicobico.content

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.menu.Menu
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import ink.tooru.bicobico.R
import ink.tooru.bicobico.platform.ChatImageActivity
import ink.tooru.bicobico.data.*
import kotlinx.coroutines.*

@Composable
internal fun Messages(account: Account, open: (Clip) -> Unit, refresh: Int, sync: () -> Unit) {
    var kind by remember { mutableStateOf(Inbox.REPLY) }
    var selected by remember { mutableStateOf<Message?>(null) }
    val list = key(kind) { rememberLazyListState() }
    var rows by remember(kind) { mutableStateOf(emptyList<Message>()) }
    val pageIndex = remember(kind) {
        PageIndex<Message,String> { it.inboxKey ?: "message:${it.mid}:${it.time}:${it.text}" }
    }
    var next by remember(kind) { mutableStateOf<Long?>(null) }
    var cursor by remember(kind,refresh) { mutableStateOf<Long?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var busy by remember(kind,refresh) { mutableStateOf(selected == null) }
    var error by remember { mutableStateOf("") }
    val current = selected
    val scope = key(kind) { rememberCoroutineScope() }
    val drafts = remember(account.revision) { mutableStateMapOf<Long,String>() }
    var changing by remember(kind) { mutableLongStateOf(0) }
    var actionError by remember { mutableStateOf("") }
    fun read(peer: Message, seq: Long) {
        account.receipts.read(peer,seq,{ target ->
            account.changeChat(peer.conversation,ChatAction.READ,target)
        },sync)
    }
    fun manage(peer: Message, action: ChatAction) {
        if (changing != 0L) return
        val id = peer.conversation
        changing = id
        actionError = ""
        scope.launch {
            try {
                if (action == ChatAction.READ) {
                    val seq = peer.seq.takeIf { it > 0 } ?: account.conversation(peer,null).items.maxOfOrNull { it.seq }
                    if (seq == null || seq <= 0) throw ServiceError("未找到可标记的消息，请刷新重试")
                    read(if (peer.seq > 0) peer else peer.copy(seq = seq),seq)
                    if (peer.seq == 0L) rows = rows.map { if (it.conversation == id) it.copy(seq = seq) else it }
                } else {
                    account.changeChat(id,action)
                    rows = rows.mapNotNull {
                        if (it.conversation != id) it else when (action) {
                            ChatAction.REMOVE -> null
                            ChatAction.PIN, ChatAction.UNPIN -> it.copy(pinned = action == ChatAction.PIN)
                            ChatAction.MUTE, ChatAction.UNMUTE -> it.copy(muted = action == ChatAction.MUTE)
                            else -> it
                        }
                    }.sortedWith(compareByDescending<Message> { it.pinned }.thenByDescending { it.time })
                    if (action == ChatAction.REMOVE) drafts.remove(id)
                    sync()
                }
            } catch (e: Exception) { actionError = e.readable() }
            finally { changing = 0 }
        }
    }
    val icons by produceState(emptyMap<String,String>(),account.revision) {
        try {
            val packages = account.get("/x/emote/user/panel/web?business=reply").optJSONArray("packages")
            value = packages.objects().flatMap { messageEmotes(it).entries }.associate { it.toPair() }
        } catch (e: Exception) { e.readable() }
    }
    LaunchedEffect(kind,cursor,refresh,retry) {
        if (selected != null) {
            busy = false
            return@LaunchedEffect
        }
        busy = true
        error = ""
        try {
            val page = account.inbox(kind,cursor)
            rows = pageIndex.append(if (cursor == null) emptyList() else rows,page.items)
            next = page.next
            sync()
        } catch (e: Exception) { error = e.readable() }
        finally { busy = false }
    }
    Column(Modifier.fillMaxSize(),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Inbox.entries.forEach { k ->
                PanelTab(k.label,k == kind,Modifier.width(110.dp)) { kind = k; selected = null; actionError = "" }
            }
        }
        if (current == null && actionError.isNotBlank()) Text(actionError,color = pink)
        Box(Modifier.fillMaxSize()) {
            when {
                current == null -> {
                    RefreshViewport(list)
                    val end = rememberPageEnd(list, rows.size, refresh)
                    LazyColumn(Modifier.fillMaxSize(),state = list,verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 12.dp)) {
                        itemsIndexed(rows,key = { i, row -> row.inboxKey ?: "message-$i" },
                            contentType = { _, row -> row.conversation > 0 }) { _, row ->
                            val item = account.receipts.project(row)
                            val shape = RoundedCornerShape(20.dp)
                            val privateChat = item.conversation > 0
                            Row(Modifier.fillMaxWidth().background(primary.copy(.05f),shape)
                                .semantics { contentDescription = if (privateChat) "查看私信会话" else "查看消息详情" }
                                .target(shape) { if (changing == 0L) { selected = item; actionError = "" } }.padding(16.dp,14.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Box(if (privateChat) Modifier else Modifier.avatarTarget(item.mid)) { Avatar(item.avatar,item.author) }
                                Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(item.author,Modifier.weight(1f).then(if (privateChat) Modifier else Modifier.author(item.mid)),color = primary,fontWeight = FontWeight.Bold,
                                            fontSize = 18.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
                                        if (item.pinned) Text("置顶",color = secondary,fontSize = 13.sp)
                                        if (item.muted) Text("免打扰",color = secondary,fontSize = 13.sp)
                                        if (item.unread > 0) Text(if (item.unread > 99) "99+" else item.unread.toString(),color = Color.White,fontSize = 13.sp,
                                            modifier = Modifier.background(if (item.muted) secondary else pink,RoundedCornerShape(12.dp)).padding(7.dp,2.dp))
                                        Text(publishedAt(item.time),color = secondary,fontSize = 14.sp)
                                    }
                                    val draft = drafts[item.conversation]
                                    if (!draft.isNullOrBlank()) Text("[草稿] $draft",color = pink,maxLines = 1,overflow = TextOverflow.Ellipsis)
                                    else MessageText(item,icons,2)
                                    if (account.receipts.errors.containsKey(item.conversation))
                                        Action("已读同步失败，重试") { manage(item,ChatAction.READ) }
                                    if (item.pictures.isNotEmpty()) {
                                        val navigator = com.pico.spatial.ui.platform.containers.LocalSpatialNavigator.current
                                        FocusImage(item.pictures.first().url,"消息图片预览",
                                            Modifier.size(74.dp).clip(RoundedCornerShape(10.dp)).background(primary.copy(.04f))
                                                .target { navigator.openGallery(item.pictures,0) },thumbnail = true)
                                    }
                                }
                                if (privateChat) ChatMenu(item,changing == 0L && !busy) { manage(item,it) }
                                else Text("›",color = secondary,fontSize = 23.sp,modifier = Modifier.align(Alignment.CenterVertically))
                            }
                        }
                        item(key = end.key) {
                            when {
                                busy -> Notice("正在加载…")
                                error.isNotBlank() -> Notice(error) { retry++ }
                                next != null -> end.LoadMore(requireNotNull(next)) { busy = true; cursor = next }
                                rows.isEmpty() -> Notice("暂无消息")
                            }
                        }
                    }
                }
                current.conversation > 0 -> key(current.conversation) {
                    Conversation(account,current,icons,open,refresh,drafts, { read(current,it) }, { latest ->
                        rows = rows.map { if (it.conversation == current.conversation)
                            it.withPreview(latest,account.user?.id ?: 0) else it }
                    }) { selected = null }
                }
                else -> Column(Modifier.fillMaxSize(),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    MessageHeader(current) { selected = null }
                    Column(Modifier.fillMaxWidth().verticalScroll(refreshScroll()).background(primary.copy(.05f),
                        RoundedCornerShape(20.dp)).padding(22.dp),verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(publishedAt(current.time),color = secondary,fontSize = 15.sp)
                        MessageContent(current,icons,open)
                    }
                }
            }
        }
    }
}

@Composable private fun MessageHeader(item: Message,back: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp),verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BackButton(back)
        Box(Modifier.avatarTarget(item.mid)) { Avatar(item.avatar,item.author) }
        Text(item.author,Modifier.weight(1f).author(item.mid),fontWeight = FontWeight.Bold,color = primary,
            fontSize = 20.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
    }
}

@Composable private fun ChatMenu(peer: Message, enabled: Boolean, change: (ChatAction) -> Unit) {
    var expanded by remember(peer.conversation) { mutableStateOf(false) }
    var confirm by remember(peer.conversation) { mutableStateOf(false) }
    Box {
        Tool(R.drawable.ic_ellipsis,"会话操作",enabled) { expanded = true; confirm = false }
        if (expanded && enabled) Menu(onDismissRequest = { expanded = false }) {
            Column(Modifier.width(186.dp)) {
                fun choose(action: ChatAction) { expanded = false; change(action) }
                if (confirm) {
                    Text("从会话列表删除？",Modifier.padding(12.dp),color = primary)
                    Choice("取消",false) { expanded = false }
                    Choice("确认删除",false) { choose(ChatAction.REMOVE) }
                } else {
                    if (peer.unread > 0) Choice("标为已读",false) { choose(ChatAction.READ) }
                    Choice(if (peer.pinned) "取消置顶" else "置顶",false) {
                        choose(if (peer.pinned) ChatAction.UNPIN else ChatAction.PIN)
                    }
                    Choice(if (peer.muted) "关闭免打扰" else "开启免打扰",false) {
                        choose(if (peer.muted) ChatAction.UNMUTE else ChatAction.MUTE)
                    }
                    Choice("删除会话",false) { confirm = true }
                }
            }
        }
    }
}

@Composable private fun Conversation(account: Account,peer: Message,icons: Map<String,String>,
    open: (Clip) -> Unit,refresh: Int,drafts: MutableMap<Long,String>,read: (Long) -> Unit,
    preview: (Message) -> Unit,back: () -> Unit) {
    val list = refreshList()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val focus = LocalFocusManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val id = peer.conversation
    var rows by remember { mutableStateOf(emptyList<Message>()) }
    var next by remember { mutableStateOf<Long?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var actionError by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var attachment by remember { mutableStateOf<ByteArray?>(null) }
    var picking by remember { mutableStateOf(false) }
    var reportStatus by remember { mutableStateOf("") }
    var fresh by remember { mutableStateOf(false) }
    var loadingOlder by remember { mutableStateOf(false) }
    var olderError by remember { mutableStateOf("") }
    var latestSeq by remember { mutableLongStateOf(0) }
    val draft = drafts[id].orEmpty()
    fun jump() {
        fresh = false
        list.requestScrollToItem(0)
    }
    fun loadOlder() {
        val before = next ?: return
        if (loadingOlder) return
        loadingOlder = true
        olderError = ""
        scope.launch {
            try {
                val page = account.conversation(peer,before)
                rows = mergeChat(rows,page.items)
                next = page.next
            } catch (e: Exception) { olderError = e.readable() }
            finally { loadingOlder = false }
        }
    }
    LaunchedEffect(refresh,retry,lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var first = true
            while (true) {
                busy = first
                try {
                    val page = account.conversation(peer,null)
                    val latest = page.items.lastOrNull()
                    val follow = !list.canScrollBackward || rows.isEmpty()
                    if (rows.isEmpty()) next = page.next
                    else if (page.next != null && page.items.none { freshRow -> rows.any { it.chatKey == freshRow.chatKey } }) {
                        // More than one page arrived while suspended. Don't skip the gap.
                        next = page.next
                    }
                    rows = mergeChat(rows,page.items)
                    if (latest != null && latest.seq >= latestSeq) {
                        if (latest.seq > latestSeq) {
                            if (follow) jump() else fresh = true
                        }
                        latestSeq = latest.seq
                        preview(rows.first())
                    }
                    error = ""
                } catch (e: Exception) { error = e.readable() }
                finally { busy = false }
                first = false
                delay(if (error.isEmpty()) 12000L else 30000L)
            }
        }
    }
    // The layout key must match the latest fetched row, not the previous frame
    // at index zero. Paging backwards never advances the read position.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow {
                val newest = rows.firstOrNull()
                val visible = list.layoutInfo.visibleItemsInfo.any { it.index == 0 && it.key == newest?.chatKey }
                if (visible && newest != null && newest.seq == latestSeq && !list.canScrollBackward)
                    latestSeq else 0L
            }.collect { seq ->
                if (seq > 0) {
                    fresh = false
                    read(seq)
                }
            }
        }
    }
    fun report(message: Message, reason: Int) {
        if (sending || message.mid != id) return
        sending = true
        actionError = ""
        scope.launch {
            try {
                account.changeChat(id,ChatAction.REPORT,content = message.key,reportReason = reason)
                reportStatus = "举报已提交"
            } catch (e: Exception) { actionError = e.readable() }
            finally { sending = false }
        }
    }
    fun submit(recall: Message? = null, image: ByteArray? = null) {
        if (sending) return
        val content = recall?.key ?: draft.trim()
        if (content.isEmpty() && image == null) return
        sending = true
        actionError = ""
        scope.launch {
            try {
                if (image != null) account.sendChatImage(id,image)
                else account.changeChat(id,if (recall == null) ChatAction.SEND else ChatAction.RECALL,content = content)
                if (recall == null) {
                    if (image != null) attachment = null else drafts.remove(id)
                    focus.clearFocus()
                    jump()
                    account.inboxVersion++
                } else {
                    rows = rows.map { if (it.key == recall.key) it.retracted() else it }
                    rows.firstOrNull()?.let(preview)
                }
                retry++
            } catch (e: Exception) { actionError = e.readable() }
            finally { sending = false }
        }
    }
    Column(Modifier.fillMaxSize()) {
        MessageHeader(peer,back)
        if (error.isNotBlank()) Action("$error · 重新加载") { retry++ }
        account.receipts.errors[id]?.let {
            Action("已读同步失败 · ${it.readable()} · 重试") { read(latestSeq) }
        }
        val older = rememberPageEnd(list, rows.size, refresh)
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state = list,reverseLayout = true,
            contentPadding = PaddingValues(12.dp),verticalArrangement = Arrangement.spacedBy(14.dp,Alignment.Bottom)) {
            items(rows,key = { it.chatKey }) { m ->
                val mine = m.mid == account.user?.id
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(12.dp,if (mine) Alignment.End else Alignment.Start)) {
                    if (!mine) Box(Modifier.avatarTarget(m.mid)) { Avatar(m.avatar,m.author) }
                    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(.74f),
                        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(publishedAt(m.time),fontSize = 13.sp,color = secondary)
                            if (!m.withdrawn) MessageMenu(m,mine,!sending,{ submit(m) }) { report(m,it) }
                        }
                        Column(Modifier.background(if (mine) pink.copy(.10f) else primary.copy(.065f),
                            RoundedCornerShape(18.dp)).padding(14.dp,10.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            MessageContent(m,icons,open)
                        }
                    }
                    if (mine) Box(Modifier.avatarTarget(m.mid)) { Avatar(m.avatar,m.author) }
                }
            }
            item(key = older.key) {
                Box(Modifier.fillMaxWidth(),contentAlignment = Alignment.Center) {
                    when {
                        busy || loadingOlder -> Notice("正在加载…")
                        olderError.isNotBlank() -> Notice(olderError) { loadOlder() }
                        next != null -> older.LoadMore(requireNotNull(next), "查看更早的消息", ::loadOlder)
                        rows.isEmpty() && error.isEmpty() -> Notice("暂无聊天记录")
                        rows.isNotEmpty() -> Text("已到会话开头",color = secondary,fontSize = 14.sp)
                    }
                }
            }
        }
        if (fresh) Action("有新消息 · 回到底部",modifier = Modifier.align(Alignment.CenterHorizontally)) { jump() }
        if (actionError.isNotBlank()) Text(actionError,color = pink,fontSize = 15.sp)
        if (reportStatus.isNotEmpty()) Action("$reportStatus · 知道了") { reportStatus = "" }
        attachment?.let { bytes ->
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FocusImage(bytes,"待发送图片",Modifier.size(90.dp).clip(RoundedCornerShape(12.dp)),thumbnail = true)
                Text("发送原图给 ${peer.author}",Modifier.weight(1f),maxLines = 1,color = primary)
                Action("取消",enabled = !sending) { attachment = null }
                Action("发送图片",selected = true,enabled = !sending) { submit(image = bytes) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("图片",enabled = !picking && !sending && attachment == null) {
                picking = true
                actionError = ""
                scope.launch {
                    try { attachment = ChatImageActivity.pick(context) }
                    catch (e: Exception) { actionError = e.readable() }
                    finally { picking = false }
                }
            }
            TextField(value = draft,onValueChange = { drafts[id] = it },enabled = !sending,
                placeholder = { Text("发送私信…") },modifier = Modifier.weight(1f).heightIn(min = 42.dp,max = 104.dp))
            Tool(R.drawable.ic_paper_plane_fill,if (sending) "正在提交" else "发送私信",
                !sending && draft.isNotBlank(),draft.isNotBlank()) { submit() }
        }
    }
}

@Composable private fun MessageMenu(message: Message,mine: Boolean,enabled: Boolean,recall: () -> Unit,report: (Int) -> Unit) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    var reason by remember { mutableIntStateOf(0) }
    val hasKey = message.key.isNotBlank() && message.key != "0"
    val canRecall = mine && message.kind in listOf(1,2) && hasKey
    val canReport = !mine && hasKey
    if (message.text.isBlank() && !canRecall && !canReport) return
    Box {
        Tool(R.drawable.ic_ellipsis,"消息操作",enabled) {
            expanded = true; confirm = false; reporting = false; reason = 0
        }
        if (expanded) Menu(onDismissRequest = { expanded = false }) {
            Column(Modifier.width(172.dp)) {
                if (reporting) {
                    if (reason == 0) reportReasons.forEach { (code,label) ->
                        Choice(label,false) { reason = code }
                    } else {
                        Text("举报：${reportReasons[reason]}",Modifier.padding(12.dp),color = primary)
                        Choice("取消",false) { expanded = false }
                        Choice("确认举报",false) { expanded = false; report(reason) }
                    }
                } else if (confirm) {
                    Choice("取消",false) { expanded = false }
                    Choice("确认撤回",false) { expanded = false; recall() }
                } else {
                    if (message.text.isNotBlank()) PopupAction("复制文字",R.drawable.ic_copy) {
                        context.getSystemService(android.content.ClipboardManager::class.java)
                            ?.setPrimaryClip(android.content.ClipData.newPlainText("私信",message.text))
                        expanded = false
                    }
                    if (canRecall) PopupAction("撤回",R.drawable.ic_arrow_left) { confirm = true }
                    if (canReport) PopupAction("举报",R.drawable.ic_info_circle) { reporting = true }
                }
            }
        }
    }
}

@Composable private fun MessageText(m: Message,icons: Map<String,String>,lines: Int = Int.MAX_VALUE) {
    if (m.text.isBlank()) return
    val emotes = remember(icons,m) { icons.filterKeys { it in m.text } + m.emotes }
    EmoteText(m.text,emotes,17,25,lines)
}

@Composable private fun MessageContent(m: Message,icons: Map<String,String>,open: (Clip) -> Unit) {
    MessageText(m,icons)
    if (m.quote.isNotBlank()) Box(Modifier.fillMaxWidth().background(primary.copy(.06f),RoundedCornerShape(14.dp)).padding(12.dp)) {
        EmoteText(m.quote,icons.filterKeys { it in m.quote } + m.emotes,16,23)
    }
    if (m.pictures.isNotEmpty()) Pictures(m.pictures,detail = true,comment = true,label = "查看消息图片")
    for (card in m.cards) {
        val shape = RoundedCornerShape(14.dp)
        val clip = Clip(card.title,m.author,card.cover,card.bvid)
        val preview = rememberPreviewFocus(clip.key)
        val action = if (card.bvid.isEmpty()) Modifier else Modifier.previewFocus(preview).target(shape) { open(clip) }
        Row(Modifier.fillMaxWidth().background(primary.copy(.055f),shape).then(action).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),verticalAlignment = Alignment.CenterVertically) {
            if (card.cover.isNotBlank()) {
                if (card.bvid.isNotBlank()) VideoCover(clip,preview,Modifier.width(120.dp)
                    .aspectRatio(16f/9).clip(RoundedCornerShape(10.dp)),320)
                else Box(Modifier.width(120.dp)) {
                    Pictures(listOf(Picture(card.cover,16f/9)),detail = true,label = "查看消息图片")
                }
            }
            Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MessageText(m.copy(text = card.title.ifBlank { if (card.bvid.isNotBlank()) "播放视频" else "" }),icons)
                if (card.subtitle.isNotBlank()) Text(card.subtitle,fontSize = 14.sp,color = secondary)
            }
        }
    }
    if (m.bvid.isNotEmpty() || m.room > 0 || m.episode > 0)
        Action(if (m.room > 0) "进入直播间" else "播放视频") {
            open(Clip(m.text.take(80),m.author,m.pictures.firstOrNull()?.url.orEmpty(),m.bvid,room=m.room,episode=m.episode))
        }
}
