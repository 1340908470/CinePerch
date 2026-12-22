package ink.tooru.bicobico.content

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.request.ImageRequest
import coil.size.Scale
import com.pico.spatial.ui.platform.LocalSpatialContainerStateManager
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.menu.Menu
import com.pico.spatial.ui.design.Text
import ink.tooru.bicobico.R
import ink.tooru.bicobico.data.*
import kotlinx.coroutines.launch

private data class Creator(val mid: Long, val name: String, val avatar: String)

@Composable
internal fun DynamicPage(account: Account, user: Profile, open: (Clip) -> Unit) {
    val visit = LocalCreator.current
    var filter by remember { mutableStateOf(PostFilter.ALL) }
    val selected = 0L
    val control = rememberRefreshControl()
    var refresh by remember { mutableIntStateOf(0) }
    var creators by remember { mutableStateOf(listOf(Creator(user.id, "我", user.face))) }
    var follows by remember { mutableStateOf(emptyList<Creator>()) }
    var more by remember { mutableStateOf<String?>(null) }
    var fetch by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(fetch) {
        busy = true
        failed = false
        try {
            val page = account.library(Destination(Shelf.FOLLOWING), more)
            follows = follows + page.entries.mapNotNull { entry ->
                entry.destination?.let { Creator(it.id, entry.title, entry.image) }
            }
            more = page.next
        } catch (e: Exception) { e.readable(); failed = true }
        finally { busy = false }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
        Row(Modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            PostFilter.entries.forEach { tab ->
                PanelTab(tab.label,filter == tab,Modifier.width(82.dp)) { filter = tab }
            }
            Spacer(Modifier.weight(1f))
            RefreshButton(onClick = control::refresh)
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val authors = remember(creators, follows) {
                (listOf(Creator(0, "全部动态", "")) + creators + follows).distinctBy { it.mid }
            }
            val authorList = rememberLazyListState()
            val authorEnd = rememberPageEnd(authorList, authors.size)
            LazyColumn(Modifier.width(100.dp), state = authorList, verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 24.dp)) {
                items(authors, key = { it.mid }) { creator ->
                    val active = selected == creator.mid
                    Column(Modifier.fillMaxWidth().choiceTarget(active,RoundedCornerShape(20.dp)) { if (creator.mid > 0) visit(creator.mid) else { filter = PostFilter.ALL; control.refresh() } }.padding(6.dp, 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (creator.mid == 0L) Icon(painterResource(R.drawable.ic_list_bulleted), null,
                            Modifier.size(40.dp), tint = if (active) pink else primary)
                        else Avatar(creator.avatar, creator.name)
                        Text(creator.name, color = if (active) pink else primary, fontSize = 15.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                item(key = authorEnd.key) {
                    when {
                        busy -> Notice("加载中…")
                        failed -> RefreshButton("重试加载关注列表") { fetch++ }
                        more != null -> authorEnd.LoadMore(fetch, "更多") { busy = true; fetch++ }
                    }
                }
            }
            PullRefresh(Modifier.weight(1f).fillMaxHeight(), control = control, refresh = { refresh++ }) {
                key(selected) {
                    LibraryContent(account, Destination(Shelf.FEED, selected), false, open, filter, refreshId = refresh,
                        onAuthors = { posts ->
                            if (selected == 0L) creators = (creators + posts.filter { it.mid > 0 }
                                .map { Creator(it.mid, it.author, it.avatar) }).distinctBy { it.mid }
                        }, visit = {})
                }
            }
        }
    }
}

@Composable
internal fun PostFeed(account: Account, entries: List<Entry>, loading: Boolean, error: String?, next: String?,
                      space: Boolean, filter: PostFilter, refreshId: Int, open: (Clip) -> Unit, loadMore: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        PostFeedContent(account,entries,loading,error,next,space,filter,refreshId,open,loadMore)
    }
}

@Composable
private fun PostFeedContent(account: Account, entries: List<Entry>, loading: Boolean, error: String?, next: String?,
                      space: Boolean, filter: PostFilter, refreshId: Int, open: (Clip) -> Unit, loadMore: () -> Unit) {
    val hidden = account.hidden
    val posts = remember(entries,filter,hidden) {
        entries.mapNotNull { entry ->
            entry.post?.takeIf { filter.accepts(it) && "post:${it.id}" !in hidden && "mid:${it.mid}" !in hidden }
        }
    }
    val history = remember { mutableStateListOf<Post>() }
    var selected by remember(filter) { mutableStateOf<Post?>(null) }
    val grid = key(filter) { rememberLazyStaggeredGridState() }
    val end = rememberPageEnd(grid, posts.size, refreshId)
    val detail = selected
    if (detail != null) {
        key(detail.id) {
            PostDetail(account, detail, open, { history.add(detail); selected = it }) {
                selected = history.removeLastOrNull()
            }
        }
        return
    }
    val spatial = LocalSpatialContainerStateManager.current
    // Retain scroll position and loaded posts, but release offstage image painters.
    if (!spatial.isOnstage.value && !spatial.isFocused.value) return
    RefreshViewport(grid)
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(if (space && LocalSpaceOwner.current != account.user?.id) 2 else 3), state = grid,
        modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalItemSpacing = 12.dp, contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        items(posts, key = { it.id }, contentType = { it.type }) { post ->
            val label = when {
                post.pictures.isNotEmpty() -> "打开图文动态"
                post.video != null -> "打开视频动态"
                else -> "打开动态详情"
            }
            // Keep the author's row out of the card hit target. A disabled space-owner
            // avatar must not pass a pinch through to the post underneath it.
            Column(Modifier.fillMaxWidth().background(primary.copy(alpha = .045f),RoundedCornerShape(22.dp))) {
                PostHeader(post,Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp))
                Column(Modifier.fillMaxWidth().semantics { contentDescription = label }
                    .target(RoundedCornerShape(18.dp)) { selected = post }
                    .padding(14.dp,10.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PostBody(post, open)
                    post.original?.let { original ->
                        Column(Modifier.fillMaxWidth().background(primary.copy(alpha = .06f), RoundedCornerShape(14.dp))
                            .target(RoundedCornerShape(14.dp)) { selected = original }.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("@${original.author}", Modifier.author(original.mid), color = pink, fontSize = 17.sp)
                            PostBody(original, open)
                        }
                    }
                    PostFooter(post)
                }
            }
        }
        item(key = end.key, span = StaggeredGridItemSpan.FullLine) {
            when {
                loading -> Notice("正在加载动态…")
                error != null -> Notice(error, loadMore)
                next != null -> end.LoadMore(next, "加载更多${filter.label}动态", loadMore)
                posts.isEmpty() -> Notice(if (space) "还没有动态" else "暂无此类动态")
                else -> Notice("已看完全部动态")
            }
        }
    }
}

@Composable
private fun PostDetail(account: Account, post: Post, open: (Clip) -> Unit, original: (Post) -> Unit, back: () -> Unit) {
    val owner = rememberCoroutineScope()
    val replies = remember(post.id) { Replies(owner) }
    val control = rememberRefreshControl()
    var current by remember(post.id) { mutableStateOf(post) }
    var unavailable by remember(post.id) { mutableStateOf(false) }
    var request by remember { mutableIntStateOf(0) }
    LaunchedEffect(post.id, request) {
        unavailable = false
        try { current = account.postDetail(post) }
        catch (e: Exception) { e.readable(); unavailable = true }
    }
    Row(Modifier.fillMaxSize().padding(bottom = 8.dp),horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1.35f).fillMaxHeight()) {
            Row(Modifier.fillMaxWidth().height(50.dp),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BackButton(back)
                Text(if (current.submission) "投稿详情" else "动态详情",color = primary,fontSize = 21.sp,
                    fontWeight = FontWeight.Bold)
            }
            val pager = rememberPagerState { current.pictures.size }
            val quoted = current.original
            val quotedPager = rememberPagerState { quoted?.pictures?.size ?: 0 }
            PullRefresh(Modifier.fillMaxWidth().weight(1f),control = control,refresh = { request++ }) {
                val scroll = refreshScroll()
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(12.dp,10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        PostHeader(current)
                        PostBody(current,open,pager)
                        quoted?.let { source ->
                            Column(Modifier.fillMaxWidth().background(primary.copy(.06f),RoundedCornerShape(18.dp))
                                .target(RoundedCornerShape(18.dp)) { original(source) }.padding(16.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                PostHeader(source)
                                PostBody(source,open,quotedPager)
                            }
                        }
                        if (unavailable) Notice("未能加载完整动态") { request++ }
                    }
                    if (scroll.canScrollBackward) {
                        Box(Modifier.align(Alignment.BottomEnd).padding(20.dp).size(48.dp)
                            .clip(CircleShape).windowMaterial().target(CircleShape) {
                                owner.launch { scroll.animateScrollTo(0) }
                            },contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_back_to_top),"回到顶部",Modifier.size(24.dp),tint = primary)
                        }
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (current.pictures.size > 1) PictureStrip(current.pictures,pager)
                if (quoted != null && quoted.pictures.size > 1) PictureStrip(quoted.pictures,quotedPager)
                PostFooter(current)
            }
        }
        Spacer(Modifier.fillMaxHeight().width(1.dp).background(primary.copy(.11f)))
        Column(Modifier.weight(1f).fillMaxHeight().padding(end = 8.dp)) {
            val root = replies.thread
            Row(Modifier.fillMaxWidth().height(50.dp),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (root != null) BackButton { replies.thread = null }
                val count = replies.total?.toLong() ?: current.comments
                Text(if (root != null) "共 ${root.count} 条回复" else "评论"+(count?.let { "  ${countLabel(it)}" } ?: ""),
                    color = primary,fontSize = 19.sp,fontWeight = FontWeight.Bold)
            }
            when {
                root != null -> key(root.id) { ReplyList(current.commentId,replies.repliesFor(root),root,current.commentType,post = current) }
                current.commentId > 0 && current.commentType > 0 ->
                    ReplyList(current.commentId,replies,null,current.commentType,post = current)
                else -> Notice("此动态暂无可用评论区") { request++ }
            }
        }
    }
}

@Composable
private fun PostHeader(post: Post, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Avatar(post.avatar, post.author, Modifier.avatarTarget(post.mid))
        Column(Modifier.weight(1f).author(post.mid), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(post.author, color = pink, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = listOf(post.time.ifBlank { publishedAt(post.timestamp) }, post.action)
                .filter { it.isNotBlank() }.joinToString("  ·  ")
            if (meta.isNotEmpty()) Text(meta, color = secondary, fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        MoreMenu(post.video,post = post)
    }
}

@Composable
private fun PostBody(post: Post, open: (Clip) -> Unit, pager: PagerState? = null) {
    val detail = pager != null
    if (post.article.isNotBlank()) Text(post.article, fontWeight = FontWeight.Bold, color = primary,
        fontSize = 20.sp, maxLines = if (detail) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
    if (post.text.isNotBlank() && post.text != post.article) {
        EmoteText(post.text,post.emotes,if (detail) 20 else 18,if (detail) 30 else 26,if (detail) Int.MAX_VALUE else 5)
    }
    if (post.pictures.isNotEmpty()) {
        if (pager != null) PostPictures(post.pictures,pager)
        else Pictures(post.pictures,detail = false)
    }
    post.video?.let { video ->
        val preview = rememberPreviewFocus(video.key)
        Column(Modifier.fillMaxWidth().previewFocus(preview).target { open(video) }.padding(bottom = 5.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9).clip(RoundedCornerShape(16.dp))
                .background(primary.copy(alpha = .06f))) {
                VideoCover(video,preview,Modifier.fillMaxSize(),if (detail) 1280 else 800)
                Box(Modifier.align(Alignment.BottomEnd).padding(10.dp).size(42.dp)
                    .background(Color.White.copy(alpha = .85f), RoundedCornerShape(13.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_player_play), "播放视频", Modifier.size(24.dp), tint = Color.Black)
                }
                if (post.duration.isNotBlank()) Text(post.duration, color = Color.White, fontSize = 15.sp,
                    modifier = Modifier.align(Alignment.BottomStart).padding(10.dp)
                        .background(Color.Black.copy(alpha = .65f), RoundedCornerShape(6.dp)).padding(6.dp, 3.dp))
            }
            Text(video.title, color = primary, fontSize = 18.sp, fontWeight = FontWeight.Medium,
                lineHeight = 25.sp, maxLines = if (detail) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
        }
    }
    if (post.video == null && post.pictures.isEmpty() && post.article.isBlank() &&
        post.text.isBlank() && post.original == null) {
        Text(if (detail) "原动态已删除或暂不可用" else "查看动态", color = secondary, fontSize = 18.sp)
    }
}

@Composable
internal fun Pictures(images: List<Picture>, detail: Boolean, comment: Boolean = false, preview: Boolean = false,
                      label: String = if (comment) "查看评论图片" else "查看图片") {
    val navigator = com.pico.spatial.ui.platform.containers.LocalSpatialNavigator.current
    val columns = when (images.size) { 1 -> 1; 2, 4 -> 2; else -> 3 }
    val shown = remember(images,detail,preview) {
        if (detail) images else images.take(if (preview) columns else 9)
    }
    val context = LocalContext.current
    val width = when {
        !comment -> Modifier.fillMaxWidth()
        preview -> Modifier.widthIn(max = if (columns == 1) 80.dp else 180.dp).fillMaxWidth()
        else -> Modifier.widthIn(max = if (columns == 1) 172.dp else 280.dp).fillMaxWidth()
    }
    Column(width.clip(RoundedCornerShape(if (comment) 10.dp else 14.dp)), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        remember(shown,columns) { shown.chunked(columns) }.forEachIndexed { row, group ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                group.forEachIndexed { col, picture ->
                    val index = row * columns + col
                    val tap = Modifier.target { navigator.openGallery(images,index) }
                    Box(Modifier.weight(1f).aspectRatio(if (columns == 1) picture.aspect.coerceIn(.82f, 2.4f) else 1f)
                        .then(tap).background(primary.copy(alpha = .05f)), contentAlignment = Alignment.Center) {
                        // Bound both decoded dimensions of tall strips and panoramas. The gallery
                        // still opens the original URL at full viewing resolution.
                        val description = "$label ${index + 1} / ${images.size}"
                        if (!detail && picture.aspect in .5f..3f) {
                            ListImage(picture.url,Modifier.fillMaxSize(),if (columns == 1) 800 else 384,description)
                        } else {
                            val model = remember(context,picture,detail,columns) {
                                if (detail) picture.url else ImageRequest.Builder(context).data(picture.url)
                                    .size(if (columns == 1) 1024 else 512).scale(Scale.FIT).build()
                            }
                            FocusImage(model,description,Modifier.fillMaxSize(),contentScale = ContentScale.Crop,thumbnail = true)
                        }
                        if (index == shown.lastIndex && images.size > shown.size)
                            Text("+${images.size - shown.size}", color = Color.White, fontSize = 21.sp,
                                modifier = Modifier.background(Color.Black.copy(alpha = .65f)).padding(8.dp))
                    }
                }
                repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun PostFooter(post: Post) {
    var sharing by remember(post.id) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically) {
        Box {
            Row(Modifier.heightIn(min = 40.dp).semantics { contentDescription = "生成分享卡" }
                .target { sharing = true }.padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(painterResource(R.drawable.ic_share),null,Modifier.size(20.dp),tint = secondary)
                Text(post.shares?.let(::countLabel) ?: "分享",color = secondary,fontSize = 16.sp)
            }
            if (sharing) Menu(positionProvider = panelMenuPosition(),onDismissRequest = { sharing = false }) {
                MenuCardPreview(post.cardClip,post) { sharing = false }
            }
        }
        post.comments?.let { PostCount(R.drawable.ic_message,"评论",it) }
        post.likes?.let { PostCount(R.drawable.ic_thumb_up,"点赞",it) }
    }
}

@Composable
private fun PostCount(icon: Int, name: String, count: Long) {
    Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(painterResource(icon), name, Modifier.size(20.dp), tint = secondary)
        Text(countLabel(count), color = secondary, fontSize = 16.sp)
    }
}
