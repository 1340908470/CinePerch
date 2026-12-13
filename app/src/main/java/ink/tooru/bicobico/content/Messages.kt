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
import ink.tooru.bicobico.data.*

@Composable
internal fun Messages(account: Account, open: (Clip) -> Unit, refresh: Int, sync: () -> Unit) {
    var kind by remember { mutableStateOf(Inbox.REPLY) }
    var selected by remember { mutableStateOf<Message?>(null) }
    val list = key(kind) { rememberLazyListState() }
    var rows by remember(kind) { mutableStateOf(emptyList<Message>()) }
    var next by remember(kind) { mutableStateOf<Long?>(null) }
    var cursor by remember(kind,refresh) { mutableStateOf<Long?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val current = selected
    val icons by produceState(emptyMap<String,String>(),account.revision) {
        try {
            val packages = account.get("/x/emote/user/panel/web?business=reply").optJSONArray("packages")
            value = packages.objects().flatMap { messageEmotes(it).entries }.associate { it.toPair() }
        } catch (e: Exception) { e.readable() }
    }
    LaunchedEffect(kind,cursor,refresh,retry) {
        if (selected != null) return@LaunchedEffect
        busy = true
        error = ""
        try {
            val page = account.inbox(kind,cursor)
            rows = if (cursor == null) page.items else (rows + page.items).distinctBy {
                if (it.conversation > 0) it.conversation.toString() else it.key.ifEmpty { it.time.toString() + it.text }
            }
            next = page.next
            sync()
        } catch (e: Exception) { error = e.readable() }
        finally { busy = false }
    }
    Column(Modifier.fillMaxSize(),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Inbox.entries.forEach { k ->
                PanelTab(k.label,k == kind,Modifier.width(110.dp)) { kind = k; selected = null }
            }
        }
        GalleryHost {
            when {
                current == null -> {
                    RefreshViewport(list)
                    LazyColumn(Modifier.fillMaxSize(),state = list,verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 12.dp)) {
                        items(rows) { item ->
                            val shape = RoundedCornerShape(20.dp)
                            val privateChat = item.conversation > 0
                            Row(Modifier.fillMaxWidth().background(primary.copy(.05f),shape)
                                .semantics { contentDescription = if (privateChat) "查看私信会话" else "查看消息详情" }
                                .target(shape) { selected = item }.padding(16.dp,14.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Box(if (privateChat) Modifier else Modifier.avatarTarget(item.mid)) { Avatar(item.avatar,item.author) }
                                Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(item.author,Modifier.weight(1f).then(if (privateChat) Modifier else Modifier.author(item.mid)),color = primary,fontWeight = FontWeight.Bold,
                                            fontSize = 18.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
                                        if (item.unread > 0) Text(item.unread.coerceAtMost(99).toString(),color = Color.White,fontSize = 13.sp,
                                            modifier = Modifier.background(pink,RoundedCornerShape(12.dp)).padding(7.dp,2.dp))
                                        Text(publishedAt(item.time),color = secondary,fontSize = 14.sp)
                                    }
                                    MessageText(item,icons,2)
                                    if (item.pictures.isNotEmpty()) {
                                        coil.compose.AsyncImage(item.pictures.first().url,"消息图片预览",
                                            Modifier.size(74.dp).clip(RoundedCornerShape(10.dp)).background(primary.copy(.04f)))
                                    }
                                }
                                Text("›",color = secondary,fontSize = 23.sp,modifier = Modifier.align(Alignment.CenterVertically))
                            }
                        }
                        item {
                            when {
                                busy -> Notice("正在加载…")
                                error.isNotBlank() -> Notice(error) { retry++ }
                                rows.isEmpty() -> Notice("暂无消息")
                                next != null -> Action("加载更多") { cursor = next }
                            }
                        }
                    }
                }
                current.conversation > 0 -> Conversation(account,current,icons,open,refresh) { selected = null }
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

@Composable private fun Conversation(account: Account,peer: Message,icons: Map<String,String>,
    open: (Clip) -> Unit,refresh: Int,back: () -> Unit) {
    val list = refreshList()
    var rows by remember(peer) { mutableStateOf(emptyList<Message>()) }
    var next by remember(peer) { mutableStateOf<Long?>(null) }
    var before by remember(peer,refresh) { mutableStateOf<Long?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(peer,before,refresh,retry) {
        busy = true
        error = ""
        try {
            val page = account.conversation(peer,before)
            val earlier = page.items.asReversed()
            rows = if (before == null) earlier else (rows + earlier).distinctBy {
                it.key.ifBlank { if (it.seq > 0) it.seq.toString() else it.time.toString()+it.mid+it.text }
            }
            next = page.next
            if (before == null && rows.isNotEmpty()) list.scrollToItem(0)
        } catch (e: Exception) { error = e.readable() }
        finally { busy = false }
    }
    Column(Modifier.fillMaxSize()) {
        MessageHeader(peer,back)
        LazyColumn(Modifier.fillMaxSize(),state = list,reverseLayout = true,
            contentPadding = PaddingValues(12.dp),verticalArrangement = Arrangement.spacedBy(14.dp,Alignment.Bottom)) {
            items(rows) { m ->
                val mine = m.mid == account.user?.id
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(12.dp,if (mine) Alignment.End else Alignment.Start)) {
                    if (!mine) Box(Modifier.avatarTarget(m.mid)) { Avatar(m.avatar,m.author) }
                    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(.74f),
                        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(publishedAt(m.time),fontSize = 13.sp,color = secondary)
                        Column(Modifier.background(if (mine) pink.copy(.10f) else primary.copy(.065f),
                            RoundedCornerShape(18.dp)).padding(14.dp,10.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            MessageContent(m,icons,open)
                        }
                    }
                    if (mine) Box(Modifier.avatarTarget(m.mid)) { Avatar(m.avatar,m.author) }
                }
            }
            item {
                Box(Modifier.fillMaxWidth(),contentAlignment = Alignment.Center) {
                    when {
                        busy -> Notice("正在加载…")
                        error.isNotBlank() -> Notice(error) { retry++ }
                        rows.isEmpty() -> Notice("暂无聊天记录")
                        next != null -> Action("查看更早的消息") { before = next }
                        else -> Text("已到会话开头",color = secondary,fontSize = 14.sp)
                    }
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
        val action = if (card.bvid.isEmpty()) Modifier else Modifier.target(shape) {
            open(Clip(card.title,m.author,card.cover,card.bvid))
        }
        Row(Modifier.fillMaxWidth().background(primary.copy(.055f),shape).then(action).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),verticalAlignment = Alignment.CenterVertically) {
            if (card.cover.isNotBlank()) {
                if (card.bvid.isNotBlank()) coil.compose.AsyncImage(card.cover,null,Modifier.width(120.dp)
                    .aspectRatio(16f/9).clip(RoundedCornerShape(10.dp)))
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
