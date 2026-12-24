package ink.tooru.bicobico.content

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.res.painterResource
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.windows.TabBar
import com.pico.spatial.ui.design.IconButton
import com.pico.spatial.ui.design.IconButtonDefaults
import com.pico.spatial.ui.foundation.tooltip
import ink.tooru.bicobico.R
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.disableSpatialHoverEffect
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.platform.Material
import ink.tooru.bicobico.data.*
import kotlinx.coroutines.CancellationException

internal val pink @Composable get() = if (primary.red > 0.5f) Color(0xFFFF9EBE) else Color(0xFFAF245C) // design-style: fixed-figma-color BiCoBiCo screenshot tryGesture13.png · app accent
internal val primary @Composable get() = PicoTheme.colorScheme.labelPrimary
internal val panelBacking @Composable get() = if (primary.red > .5f) Color.Black.copy(.90f) else Color.White.copy(.92f)
internal val secondary @Composable get() = PicoTheme.colorScheme.labelSecondary

@Composable
internal fun RefreshButton(label: String = "刷新", enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(
        onClick = onClick, enabled = enabled, shape = CircleShape,
        modifier = Modifier.clip(CircleShape).tooltip(text = label),
        size = IconButtonDefaults.iconButtonSize(if (LocalPlayerBar.current) 56.dp else 38.dp),
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = primary.copy(alpha = .10f), contentColor = primary
        )
    ) {
        Icon(painterResource(R.drawable.ic_refresh), label, Modifier.size(if (LocalPlayerBar.current) 26.dp else 19.dp))
    }
}

@Composable
internal fun DropdownArrow(expanded: Boolean, tint: Color = secondary) {
    Icon(painterResource(R.drawable.ic_chevron_down),null,
        Modifier.size(18.dp).rotate(if (expanded) 180f else 0f),tint = tint)
}

@Composable
internal fun Action(label: String, selected: Boolean = false, enabled: Boolean = true,
                    modifier: Modifier = Modifier, trailingIcon: (@Composable () -> Unit)? = null,
                    onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier.clip(RoundedCornerShape(30.dp)).semantics { this.selected = selected }, enabled = enabled, shape = RoundedCornerShape(30.dp),
        size = ButtonDefaults.buttonSize(minWidth = 62.dp, height = 40.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) selectedSurface else primary.copy(alpha = .10f),
            contentColor = if (selected) pink else primary
        )) {
        if (trailingIcon == null) Text(label, fontSize = 16.sp, maxLines = 1)
        else Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, fontSize = 16.sp, maxLines = 1)
            trailingIcon()
        }
    }
}

// Keep text legible even when the system compositor omits hover materials.
internal val selectedSurface @Composable get() = pink.copy(alpha = if (primary.red > .5f) .21f else .13f)

// One shape for the persistent selection and the system hover mask. Avoid a second
// translucent highlight when the pointer moves over an already selected control.
@Composable
internal fun Modifier.choiceTarget(active: Boolean, shape: androidx.compose.ui.graphics.Shape,
                                   click: () -> Unit): Modifier = clip(shape)
    .background(if (active) selectedSurface else Color.Transparent)
    .semantics { selected = active }
    .spatialHoverEffect(enabled = !active)
    .clickable(role = Role.Button,onClick = click)

internal fun Modifier.target(click: () -> Unit) = target(RoundedCornerShape(12.dp),click)

internal fun Modifier.target(shape: Shape, click: () -> Unit) =
    clip(shape).spatialHoverEffect().clickable(role = Role.Button, onClick = click)

internal fun Clip.playbackLabel(): String {
    val action = when {
        live -> "进入直播间"
        cinema -> "播放影视"
        season > 0 || episode > 0 -> "播放番剧"
        else -> "播放视频"
    }
    val name = title.ifBlank { author }
    return if (name.isBlank()) action else "$action，$name"
}

// One eye-tracking target per playable card, including its padding and byline.
internal fun Modifier.playbackTarget(clip: Clip, shape: Shape, click: () -> Unit) =
    cardTarget(clip.playbackLabel(),shape,click)

// Leave space inside the hover outline so a text glyph never touches a clipped corner.
internal fun Modifier.textTarget(click: () -> Unit) =
    target(RoundedCornerShape(7.dp),click).padding(horizontal = 5.dp)

internal fun Throwable.readable(): String {
    if (this is CancellationException) throw this
    Diagnostics.record(AppEvent.failure(this))
    return when (this) {
        is SignedOut -> "请先在「我的」登录"
        is FeedLimited -> message.orEmpty()
        is ServiceError -> message.orEmpty()
        is java.io.IOException -> "网络连接失败，请检查网络"
        else -> "内容暂时无法加载"
    }
}

@Composable
internal fun Notice(text: String, retry: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(text, color = secondary, fontSize = 19.sp)
        if (retry != null) RefreshButton("重试", onClick = retry)
    }
}

private class Feed {
    var cinema by mutableStateOf(CinemaCategory.ALL)
    var filters by mutableStateOf<Map<String,String>>(emptyMap())
    var group by mutableStateOf(LIVE_HOME)
    var groups by mutableStateOf<Map<String,List<Clip>>>(emptyMap())
    var following by mutableStateOf<List<Clip>>(emptyList())
    var recommendationIndex = 0
    var savedHome: HomeRecommendations? = null
    var sort by mutableStateOf(SeriesSort.HOT)
    var days by mutableStateOf(emptyList<AirDay>())
    var date by mutableStateOf("")
    val state = LazyGridState()
    val pageIndex = PageIndex<Clip,String> { it.key }
    var cards by mutableStateOf<List<Clip>>(emptyList())
    var page by mutableIntStateOf(1)
    var refresh by mutableIntStateOf(0)
    var error by mutableStateOf<String?>(null)
    var finished by mutableStateOf(false)
    var loaded by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
}

@Composable
internal fun HomePage(account: Account, historyVersion: Int, navigation: HomeNavigation, facing: Boolean,
                      showPlayer: () -> Unit, browse: (WatchFeed) -> Unit, open: (Clip) -> Unit) {
    val context = LocalContext.current
    val storage = viewingPreferences(account.user?.id ?: 0)
    val prefs = remember(storage) { context.getSharedPreferences(storage, Context.MODE_PRIVATE) }
    val recent = remember(historyVersion, prefs) { prefs.localViewingHistory() }
    var channel by remember { mutableStateOf(Channel.HOME) }
    LaunchedEffect(account) { if (account.checking) account.restore() }
    LaunchedEffect(account.revision, account.showBadge, account.inboxVersion) {
        if (!account.showBadge || account.user == null) return@LaunchedEffect
        while (true) {
            try { account.unreadCount = account.unread() } catch (e: Exception) { e.readable() }
            kotlinx.coroutines.delay(90000)
        }
    }
    LaunchedEffect(account.revision) {
        account.reloadPreferences()
        if (account.user != null) try { account.enrich() } catch (e: Exception) { e.readable() }
    }
    val feeds = remember(account.revision) { Channel.entries.associateWith { Feed() } }
    var recommendationTab by remember { mutableStateOf(Channel.HOME) }
    val section = if (channel == Channel.HOME) recommendationTab else channel
    val feed = feeds.getValue(section)
    val control = key(section,feed) { rememberRefreshControl() }
    val search = navigation.search
    val searching = search != null
    // PICO anchors the whole navigation strip outside the content window.
    val tabs = remember { Channel.entries.filterNot { it == Channel.MINE || it == Channel.HOT } }
    val mine = !searching && channel == Channel.MINE
    val destination = when {
        searching -> 0
        mine -> tabs.size + 1
        else -> tabs.indexOf(channel) + 1
    }
    val position = animateFloatAsState(destination.toFloat(),tween(190),label = "导航选择")
    val tint = pink
    val density = LocalDensity.current
    var tabWidth by remember(density) { mutableStateOf(76.dp) }
    val maskClip = navigation.playingClip?.takeIf { !account.autoHideHome && account.autoBlurHome && !navigation.homeMaskDismissed }
    val showNavigation = maskClip == null && !navigation.homeHidden
    // The tab strip, profile and page are siblings on the caption plane.
    val navAnchor = NormalizedPoint3D.TopFront
    if (showNavigation) {
        fun choose(index: Int) {
            when (index) {
                0 -> navigation.search = if (searching) null else SearchRequest()
                destination -> control.reselect()
                else -> { navigation.search = null; channel = tabs[index - 1] }
            }
        }
        val label: @Composable (Int) -> Unit = { index ->
            if (index == 0) Box(Modifier.size(46.dp),contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_search),"搜索",Modifier.size(25.dp),tint = primary)
            } else Text(tabs[index - 1].label,fontSize = 20.sp,color = primary,
                fontWeight = if (index == destination) FontWeight.SemiBold else FontWeight.Medium)
        }
        if (facing) Augment(anchor = navAnchor,alignment = AugmentContentAlignment.TopCenter,
            offset = DpOffset3D(0.dp,(-88).dp,0.dp),enableMaterialBackground = false,cornerRadius = 32.dp) {
            Row(Modifier.glassWindow(CircleShape,Material.Regular).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (index in 0..tabs.size) {
                    Box(Modifier.size(tabWidth,48.dp).navigationLens(index,index == destination,position,tint)
                        .target(CircleShape) { choose(index) },contentAlignment = Alignment.Center) { label(index) }
                }
            }
        } else TabBar {
            for (index in 0..tabs.size) {
                val measure = if (index == 0) Modifier.onSizeChanged { tabWidth = with(density) { it.width.toDp() } }
                    .width(76.dp) else Modifier
                item(selected = false,modifier = measure.navigationLens(index,index == destination,position,tint),
                    onClick = { choose(index) },mainContent = { label(index) })
            }
        }
    }
    // Both bars use equal widths, 4dp gaps and 8dp padding at each end.
    val barWidth = tabWidth * (tabs.size + 1) + 4.dp * tabs.size + 16.dp
    if (showNavigation) Augment(anchor = navAnchor, alignment = AugmentContentAlignment.TopCenter,
        offset = DpOffset3D(barWidth / 2 + 12.dp + 32.dp, (-88).dp, 0.dp),
        enableMaterialBackground = false, cornerRadius = 32.dp) {
        Box(Modifier.size(64.dp),contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().glassWindow(CircleShape,Material.Regular).choiceTarget(mine,CircleShape) {
                if (mine) control.reselect()
                else { navigation.search = null; channel = Channel.MINE }
            },contentAlignment = Alignment.Center) {
                val user = account.user
                if (user == null) Icon(painterResource(R.drawable.ic_person_fill),"我的",Modifier.size(28.dp),tint = primary)
                else AsyncImage(user.face,"我的",Modifier.size(46.dp).clip(CircleShape),
                    placeholder = painterResource(R.drawable.bili_default_avatar),
                    error = painterResource(R.drawable.bili_default_avatar),contentScale = ContentScale.Crop)
            }
            if (account.showBadge && account.unreadCount > 0)
                Text(if (account.unreadCount>99) "99+" else account.unreadCount.toString(),
                    color = Color.White,fontSize = 13.sp,modifier = Modifier.align(Alignment.TopEnd)
                        .padding(top = 6.dp,end = 5.dp).background(PicoTheme.colorScheme.error,CircleShape)
                        .padding(6.dp,2.dp))
        }
    }
    val page: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().glassWindow(RoundedCornerShape(24.dp),Material.Regular)) {
            // PICO resolves spatial hover separately from Compose pointer hit testing.
            val backdrop = if (maskClip == null) Modifier else Modifier
                .disableSpatialHoverEffect(true)
                .focusProperties { canFocus = false }
                .blur(16.dp)
                .clearAndSetSemantics {}
            Box(Modifier.fillMaxSize().then(backdrop)) {
                if (search != null) key(account.revision,search) {
                    SearchPage(account,prefs,open,search.term) { navigation.search = null }
                } else HomeSection(section,feed,control,account,recent,open,navigation,showPlayer,
                    browse = { cards ->
                        val first = feed.state.firstVisibleItemIndex.coerceIn(0,cards.lastIndex)
                        val cursor = if (section == Channel.HOME) feed.recommendationIndex else feed.loaded + 1
                        browse(WatchFeed(section,account.revision,cursor,cards.drop(first),prefs))
                    }) { recommendationTab = it }
            }
            if (maskClip != null) PlaybackMask(maskClip,showPlayer) { navigation.homeMaskDismissed = true }
        }
    }
    if (facing) FacingPanel(24.dp,navigation.homeHidden,page) else page()
}

@Composable
private fun PlaybackMask(clip: Clip, showPlayer: () -> Unit, dismiss: () -> Unit) {
    Box(Modifier.fillMaxSize(),contentAlignment = Alignment.Center) {
        // Block input to the grid without making the whole window a dismissal target.
        Box(Modifier.matchParentSize().background(panelBacking.copy(alpha = .55f))
            .pointerInput(Unit) { awaitPointerEventScope {
                while (true) awaitPointerEvent().changes.forEach { it.consume() }
            } })
        Column(Modifier.width(372.dp).background(panelBacking,RoundedCornerShape(30.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.fillMaxWidth().height(189.dp).clip(RoundedCornerShape(16.dp)).background(primary.copy(.07f)),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_player_play),null,Modifier.size(54.dp),tint = primary.copy(.18f))
                if (clip.cover.isNotBlank()) ListImage(clip.cover,Modifier.fillMaxSize(),960)
            }
            Column(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Spacer(Modifier.size(9.dp).background(pink,CircleShape))
                    Text(if (clip.live) "正在直播" else "正在播放",color = pink,fontSize = 17.sp,fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.height(8.dp))
                Text(clip.title,color = primary,fontWeight = FontWeight.Bold,fontSize = 23.sp,lineHeight = 29.sp,
                    maxLines = 2,overflow = TextOverflow.Ellipsis)
                if (clip.author.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(clip.author,color = secondary,fontSize = 17.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                    Button(onClick = showPlayer,shape = CircleShape,
                        size = ButtonDefaults.buttonSize(minWidth = 168.dp,height = 52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = pink,contentColor = panelBacking.copy(alpha = 1f))) {
                        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(painterResource(R.drawable.ic_player_play),null,Modifier.size(20.dp))
                            Text("继续观看",fontSize = 18.sp,fontWeight = FontWeight.Medium)
                        }
                    }
                    Button(onClick = dismiss,shape = CircleShape,
                        size = ButtonDefaults.buttonSize(minWidth = 148.dp,height = 52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = primary.copy(.08f),contentColor = primary)) {
                        Text("继续浏览",fontSize = 18.sp,fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlaying(title: String,showPlayer: () -> Unit) {
    Row(Modifier.widthIn(max = 306.dp).height(40.dp).background(pink.copy(.10f),CircleShape)
        .target(CircleShape,showPlayer).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Icon(painterResource(R.drawable.ic_player_play),null,Modifier.size(16.dp),tint = pink)
        Text("正在播放",color = pink,fontSize = 15.sp,fontWeight = FontWeight.Medium,maxLines = 1)
        key(title) {
            Text(title,modifier = Modifier.weight(1f,fill = false).basicMarquee(iterations = Int.MAX_VALUE,
                initialDelayMillis = 1200,repeatDelayMillis = 1500,velocity = 34.dp),
                fontSize = 15.sp,color = primary,softWrap = false,maxLines = 1,overflow = TextOverflow.Clip)
        }
    }
}

@Composable
private fun HomeSection(channel: Channel,feed: Feed,control: RefreshControl,account: Account,
                        recent: List<Clip>,open: (Clip) -> Unit,navigation: HomeNavigation,showPlayer: () -> Unit,
                        browse: (List<Clip>) -> Unit, selectRecommendation: (Channel) -> Unit) {
    if (channel == Channel.MINE || channel == Channel.FEED) {
        CompositionLocalProvider(LocalRefresh provides control) {
            key(channel,account.revision) { MyPage(account, recent, channel == Channel.FEED, navigation, open) }
        }
        return
    }
    // Wait for the account before choosing its cache, without flashing a network notice.
    val playerTitle = navigation.playingClip?.title
    if (channel == Channel.HOME && account.checking) return
    val timetable = channel == Channel.SERIES && feed.sort == SeriesSort.HOT
    LaunchedEffect(timetable,feed,feed.refresh) {
        if (timetable) try {
            val schedule = Bili.schedule()
            feed.days = schedule
            if (schedule.none { it.date == feed.date }) feed.date = schedule.firstOrNull { it.today }?.date.orEmpty()
        } catch (e: Exception) { e.readable() }
    }
    val live = channel == Channel.LIVE
    val cinema = channel == Channel.CINEMA
    val followed = live && feed.group == LIVE_FOLLOWED
    LaunchedEffect(feed,feed.refresh,feed.group) {
        if (live && feed.group == LIVE_HOME && account.user != null) {
            try { feed.following = account.followedLive(1) } catch (e: Exception) { e.readable() }
        }
    }
    val homePrefs = if (channel == Channel.HOME) {
        LocalContext.current.getSharedPreferences(viewingPreferences(account.user?.id ?: 0),Context.MODE_PRIVATE)
    } else null
    LaunchedEffect(channel, feed, feed.page, feed.refresh) {
        if (feed.loaded == feed.page) return@LaunchedEffect
        feed.error = null
        try {
            if (homePrefs != null && feed.page == 1 && feed.refresh == 0) {
                val saved = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    HomeRecommendations.decode(homePrefs.getString("homeRecommendations",null))
                }
                if (saved != null) {
                    feed.savedHome = saved
                    feed.cards = saved.cards
                    feed.recommendationIndex = saved.nextIndex
                    feed.loaded = 1
                    Diagnostics.record(AppEvent.HOME_READY)
                    return@LaunchedEffect
                }
            }
            feed.loading = true
            val items = when {
                channel == Channel.HOME -> account.recommendations(feed.recommendationIndex,feed.page > 1)
                    .also { feed.recommendationIndex++ }
                cinema -> account.cinemaPage(feed.cinema,feed.filters,feed.page)
                followed -> account.followedLive(feed.page)
                live -> {
                    val groups = try { account.liveDirectory() } catch (e: Exception) {
                        e.readable()
                        if (feed.group != LIVE_HOME || e is SignedOut || e is ServiceError) throw e
                        mapOf(LIVE_HOME to Bili.catalog(Channel.LIVE))
                    }
                    feed.groups = groups
                    if (feed.group !in groups) feed.group = LIVE_HOME
                    groups[feed.group].orEmpty()
                }
                else -> Bili.catalog(channel,feed.page,feed.sort)
            }
            val cards = mergePage(channel,feed.page,feed.cards,items,feed.pageIndex)
            feed.finished = items.isEmpty() || (channel != Channel.HOME && feed.page > 1 && cards.size == feed.cards.size) ||
                (live && (!followed || items.size < 30)) || (cinema && items.size < 24)
            if (feed.page == 1) feed.state.requestScrollToItem(0)
            feed.cards = cards
            feed.loaded = feed.page
            Diagnostics.record(AppEvent.HOME_READY)
        } catch (e: Exception) { feed.error = e.readable() }
        finally { feed.loading = false }
    }

    // The first composition and local read are neither an empty feed nor a network load.
    if (homePrefs != null && feed.refresh == 0 && feed.loaded == 0 &&
        !feed.loading && feed.error == null) return

    fun refresh() { feed.loaded = 0; feed.page = 1; feed.refresh++ }
    fun reset() {
        feed.cards = emptyList()
        feed.error = null
        feed.finished = false
        refresh()
    }
    val hidden = account.hidden
    val feedback = account.feedback
    val cards = remember(feed.cards,hidden,feedback) {
        if (hidden.isEmpty() && feedback.isEmpty()) feed.cards
        else feed.cards.filterNot { it.hiddenFromFeed(hidden,feedback) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp)) {
        Row(Modifier.fillMaxWidth().height(76.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            if (channel == Channel.HOME || channel == Channel.HOT) {
                val title = when {
                    channel == Channel.HOT -> "全站热门"
                    account.user != null -> "为你推荐"
                    else -> "游客推荐"
                }
                Text(title,color = primary,fontWeight = FontWeight.Bold,fontSize = 26.sp)
                listOf(Channel.HOME,Channel.HOT).forEach { tab ->
                    PanelTab(tab.label,channel == tab,Modifier.width(92.dp)) {
                        if (channel == tab) control.reselect() else selectRecommendation(tab)
                    }
                }
            } else Text(when (channel) {
                Channel.LIVE -> "正在直播"
                Channel.SERIES -> "番剧"
                Channel.CINEMA -> "影视"
                Channel.FEED -> "关注动态"
                else -> channel.label
            }, color = primary, fontWeight = FontWeight.Bold, fontSize = 26.sp)
            if (channel == Channel.SERIES) SeriesSort.entries.forEach { sort ->
                PanelTab(sort.label,feed.sort == sort,Modifier.width(96.dp)) {
                    if (feed.sort != sort) { feed.sort = sort; feed.cards = emptyList(); refresh() }
                }
            }
            when {
                cinema -> CinemaTabs(feed.cinema,Modifier.weight(1f)) {
                    feed.cinema = it
                    feed.filters = emptyMap()
                    reset()
                }
                live -> LiveTabs(feed.groups.keys,feed.group,Modifier.weight(1f)) {
                    feed.group = it
                    val cached = feed.groups[it]
                    if (cached == null || feed.loading) reset()
                    else {
                        feed.cards = cached
                        feed.error = null
                        feed.finished = true
                        feed.loaded = 1
                        feed.page = 1
                        feed.state.requestScrollToItem(0)
                    }
                }
                else -> Spacer(Modifier.weight(1f))
            }
            if (playerTitle != null) NowPlaying(playerTitle,showPlayer)
            if (channel == Channel.HOME || channel == Channel.HOT) {
                val ready = cards.isNotEmpty() && !feed.loading
                val tint = if (ready) primary else secondary
                Row(Modifier.height(40.dp).background(primary.copy(.10f),CircleShape)
                    .then(if (ready) Modifier.target(CircleShape) { browse(cards) } else Modifier)
                    .padding(horizontal = 14.dp),verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(painterResource(R.drawable.ic_playlist_play),null,Modifier.size(20.dp),tint = tint)
                    Text(FEED_TITLE,color = tint,fontSize = 16.sp,fontWeight = FontWeight.Medium)
                }
            }
            RefreshButton(enabled = !feed.loading, onClick = control::refresh)
        }
        if (cinema && feed.cinema != CinemaCategory.FOLLOW)
            CinemaFilters(account,feed.cinema,feed.filters,feed.refresh) { feed.filters = it; reset() }
        PullRefresh(enabled = !feed.loading,control = control,refreshing = feed.loading && feed.page == 1 && feed.refresh > 0,
            refresh = ::refresh) {
            if (cards.isEmpty() && (feed.cards.isEmpty() || feed.finished)) {
                Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    Notice(feed.error ?: when {
                            feed.loading -> "正在获取内容…"
                            followed -> "关注的主播暂未开播"
                            cinema && feed.cinema == CinemaCategory.FOLLOW -> "还没有追剧，打开影片即可添加"
                            cinema -> "没有符合条件的影片，试试其他筛选条件"
                            else -> "暂无内容"
                        },
                        if (feed.error != null) control::refresh else null)
                }
            } else {
                RefreshViewport(feed.state)
                val end = rememberPageEnd(feed.state, cards.size, feed.refresh)
                val cardWidth = when (channel) {
                    Channel.SERIES, Channel.CINEMA -> 147.dp
                    Channel.HOT -> 430.dp
                    else -> 230.dp
                }
                if (homePrefs != null) {
                    val gap = with(LocalDensity.current) { 12.dp.roundToPx() }
                    val limit by remember(feed,gap) { derivedStateOf {
                        val layout = feed.state.layoutInfo
                        val size = layout.visibleItemsInfo.firstOrNull { it.contentType == Channel.HOME }?.size
                        if (size == null) 0 else twoScreenCount(layout.viewportSize.width,
                            layout.viewportSize.height,size.width,size.height,gap)
                    } }
                    LaunchedEffect(feed,cards,limit) {
                        if (limit <= 0 || cards.isEmpty()) return@LaunchedEffect
                        val first = cards.take(limit)
                        if (first == feed.savedHome?.cards) return@LaunchedEffect
                        val snapshot = HomeRecommendations(first,feed.recommendationIndex)
                        val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            snapshot.encode()
                        }
                        homePrefs.edit().putString("homeRecommendations",json).apply()
                        feed.savedHome = snapshot
                    }
                }
                LazyVerticalGrid(GridCells.Adaptive(cardWidth), state = feed.state,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 36.dp)) {
                    if (feed.error != null && feed.page == 1) item(span = { GridItemSpan(maxLineSpan) }) {
                        Notice(feed.error.orEmpty(),control::refresh)
                    }
                    if (live && feed.group == LIVE_HOME && feed.following.isNotEmpty())
                        item(key = "on-air", span = { GridItemSpan(maxLineSpan) }) {
                            LiveFollowing(feed.following.filterNot { "mid:${it.mid}" in account.hidden || it.key in account.hidden },open)
                        }
                    if (timetable && feed.days.isNotEmpty()) item(key = "calendar", span = { GridItemSpan(maxLineSpan) }) {
                        SeriesCalendar(feed.days, feed.date, { feed.date = it }, open)
                    }
                    items(cards, key = { it.key }, contentType = { channel }) { c ->
                        if (channel == Channel.HOT) PopularCard(c) { open(c) }
                        else CoverCard(c) { open(c) }
                    }
                    item(key = end.key, span = { GridItemSpan(maxLineSpan) }) {
                        when {
                            feed.error != null && feed.page > 1 -> Notice(feed.error.orEmpty()) { feed.refresh++ }
                            feed.loading && feed.page > 1 -> Notice("正在加载…")
                            !feed.finished && !feed.loading && feed.error == null && feed.loaded == feed.page ->
                                end.LoadMore(feed.page) {
                                    feed.loading = true
                                    feed.page++
                                }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PopularCard(c: Clip, open: () -> Unit) {
    GlassCard(c.playbackLabel(),open,Modifier.fillMaxWidth().height(122.dp)) {
        Row(Modifier.fillMaxSize(),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxHeight().aspectRatio(16f/9)
                .background(primary.copy(.06f),RoundedCornerShape(14.dp))) {
                ListImage(c.cover,Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)))
                if (c.duration > 0) Text(timeLabel(c.duration),Modifier.align(Alignment.BottomEnd).padding(7.dp)
                    .background(Color.Black.copy(.68f),RoundedCornerShape(7.dp)).padding(6.dp,2.dp),
                    color = Color.White,fontSize = 14.sp)
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(top = 9.dp,end = 12.dp,bottom = 9.dp)) {
                Text(c.title,Modifier.fillMaxWidth().weight(1f),maxLines = 2,overflow = TextOverflow.Ellipsis,
                    fontSize = 16.sp,lineHeight = 21.sp,fontWeight = FontWeight.Medium,color = primary)
                Text(c.author,Modifier.fillMaxWidth(),fontSize = 14.sp,color = secondary,
                    maxLines = 1,overflow = TextOverflow.Ellipsis)
                Text(videoCounts(c),Modifier.fillMaxWidth().padding(top = 3.dp),
                    fontSize = 13.sp,color = secondary,maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun videoCounts(c: Clip) = buildString {
    append(countLabel(c.views)).append(" 播放")
    c.danmaku?.let { append("   ·   ").append(countLabel(it)).append(" 弹幕") }
}

private val coverShadow = Brush.verticalGradient(0.48f to Color.Transparent, 1f to Color.Black.copy(0.72f))

@Composable
internal fun CoverCard(c: Clip, click: () -> Unit) = CoverCard(c,c.playbackLabel(),click)

@Composable
internal fun CoverCard(c: Clip, label: String, click: () -> Unit) {
    GlassCard(label,click) {
        Column(Modifier.fillMaxWidth()) {
            CoverArtwork(c)
            val text = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
            Text(c.title, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = primary,
                maxLines = 2, softWrap = true, overflow = TextOverflow.Ellipsis, modifier = text.padding(top = 6.dp).height(44.dp))
            if (!c.live && c.season == 0L && (c.views > 0 || c.danmaku != null)) {
                Text(videoCounts(c), fontSize = 13.sp, color = secondary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = text)
            }
            Row(text.padding(top = 5.dp,bottom = 10.dp),verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (c.live && c.face.isNotBlank()) ListImage(c.face,Modifier.size(25.dp).clip(CircleShape),128)
                val byline = if (c.cinema && c.author.endsWith("上映")) c.author.removeSuffix("上映")
                    .replace("年",".").replace("月",".").removeSuffix("日") else c.author
                Text(byline,Modifier.weight(1f,fill = false),color = secondary,maxLines = 1,fontSize = 14.sp,overflow = TextOverflow.Ellipsis)
                if (c.live && c.tag.isNotBlank()) Text(c.tag,Modifier.widthIn(max = 88.dp),color = secondary,
                    fontSize = 13.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun CoverArtwork(c: Clip) {
    val history = c.localHistory || c.historyMs != null
    Box(Modifier.fillMaxWidth().aspectRatio(if (c.season > 0 && !history) .76f else 16f/9).clip(RoundedCornerShape(16.dp))
        .background(primary.copy(alpha = 0.07f))) {
        ListImage(c.cover,Modifier.fillMaxSize().drawWithContent {
            drawContent()
            drawRect(coverShadow)
        })
        val opening = LocalOpening.current
        val loading by remember(opening,c.key) { derivedStateOf { opening.value == c.key } }
        if (loading) {
            Text("加载中…",color = Color.White,fontSize = 15.sp,modifier = Modifier.align(Alignment.Center)
                .background(Color.Black.copy(alpha = .65f),RoundedCornerShape(12.dp)).padding(12.dp,6.dp))
        }
        if (c.localHistory) {
            Text("本机",color = Color.White,fontSize = 13.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(9.dp)
                    .background(Color.Black.copy(.56f),RoundedCornerShape(9.dp)).padding(8.dp,3.dp))
        }
        val progress = c.historyMs
        if (progress != null && c.duration > 0 && !c.live && progress != 0L) {
            val fraction = if (progress < 0L) 1f else (progress / (1000f*c.duration)).coerceIn(0f,1f)
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(Color.White.copy(.32f))) {
                Spacer(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(pink))
            }
        }
        if (c.season > 0 && c.badge.isNotBlank()) {
            Text(c.badge, color = Color.White, fontSize = 13.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
                    .background(Color(0xE6BC3A66), RoundedCornerShape(7.dp)).padding(7.dp,3.dp)) // design-style: fixed-figma-color BiCoBiCo screenshot seriesPadFinal.png · selected filter and cover badge
        }
        if (!history && !c.live && c.season == 0L && c.episode == 0L) {
            if (c.duration > 0) Text(timeLabel(c.duration),color = Color.White,fontSize = 14.sp,
                maxLines = 1,modifier = Modifier.align(Alignment.BottomEnd).padding(9.dp,7.dp))
        } else Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(9.dp,7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (c.live && !history) Text(c.audience.takeIf { it.isNotBlank() }?.let { "$it 人看过" } ?: "${countLabel(c.views)} 人气", color = Color.White, fontSize = 14.sp, maxLines = 1)
            if (progress != null && progress != 0L && !c.live)
                Text(if (progress < 0) "已看完" else "看到 ${timeLabel(progress/1000)}",
                    color = Color.White,fontSize = 14.sp,maxLines = 1)
            Spacer(Modifier.weight(1f))
            Text(when {
                history && c.live -> "直播间"
                history && c.duration > 0 -> timeLabel(c.duration)
                history -> ""
                c.season > 0 -> c.tag
                c.duration == 0L && !c.live && c.episode == 0L -> ""
                c.live -> "● 直播中"
                c.episode > 0 -> c.author
                else -> timeLabel(c.duration)
            }, color = if (c.live) Color(0xFFFFB3CA) else Color.White, fontSize = 14.sp, maxLines = 1) // design-style: fixed-figma-color BiCoBiCo screenshot livecheck.png · live status
        }
    }
}

@Composable
private fun SeriesCalendar(days: List<AirDay>, date: String, select: (String) -> Unit, open: (Clip) -> Unit) {
    val day = days.firstOrNull { it.date == date } ?: days.first()
    Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("追番时间表",color = primary,fontWeight = FontWeight.Bold,fontSize = 19.sp)
            days.forEach { d ->
                val weekday = if (d.today) "今天" else listOf("周日","周一","周二","周三","周四","周五","周六","周日")
                    .getOrNull(d.weekday).orEmpty()
                Action("${d.date} $weekday",day.date == d.date) { select(d.date) }
            }
        }
        if (day.entries.isEmpty()) Text("当天暂无更新",color = secondary,fontSize = 16.sp)
        else key(day.date) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(day.entries,key = { it.clip.key }) { entry ->
                    val clip = entry.clip
                    GlassCard(clip.playbackLabel(),{ open(clip) },Modifier.width(140.dp),radius = 15.dp,
                        enabled = entry.released) {
                        Column(Modifier.fillMaxWidth()) {
                            Box(Modifier.fillMaxWidth().aspectRatio(.76f).clip(RoundedCornerShape(13.dp))) {
                                ListImage(clip.cover,Modifier.fillMaxSize(),384)
                                if ("中配" in clip.title || "中文配音" in clip.title || "国语" in clip.title)
                                    Text("中配",Modifier.align(Alignment.TopEnd).padding(6.dp)
                                        .background(Color.Black.copy(.72f),RoundedCornerShape(6.dp)).padding(6.dp,2.dp),
                                        color = Color.White,fontSize = 13.sp)
                                Text(entry.time,Modifier.align(Alignment.BottomStart).padding(8.dp)
                                    .background(Color.Black.copy(.67f),RoundedCornerShape(6.dp)).padding(6.dp,2.dp),
                                    color = Color.White,fontSize = 14.sp)
                            }
                            Text(clip.title,Modifier.padding(6.dp,4.dp),maxLines = 1,overflow = TextOverflow.Ellipsis,
                                color = primary,fontSize = 15.sp)
                            Text(if (entry.released) clip.author else "待更新 · ${clip.author}",
                                Modifier.padding(start = 6.dp,bottom = 7.dp),maxLines = 1,
                                overflow = TextOverflow.Ellipsis,color = secondary,fontSize = 14.sp)
                        }
                    }
                }
            }
        }
        Text("人气榜",color = primary,fontWeight = FontWeight.Bold,fontSize = 19.sp)
    }
}
