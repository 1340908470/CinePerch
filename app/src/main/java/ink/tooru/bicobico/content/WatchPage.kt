package ink.tooru.bicobico.content

import android.content.Context
import android.graphics.Region
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.pico.spatial.ui.platform.LocalSpatialContainerStateManager
import androidx.compose.ui.platform.LocalDensity
import com.pico.spatial.ui.platform.resize.SpatialContainerUtils
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.pico.spatial.ui.platform.containers.WindowContainerScope
import com.pico.spatial.ui.design.windows.SubwindowPlacement
import ink.tooru.bicobico.R
import com.pico.spatial.ui.design.Text
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.Playback
import ink.tooru.bicobico.player.VideoFormat
import ink.tooru.bicobico.player.PanoramaStage
import ink.tooru.bicobico.player.PANORAMA_STAGE
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import com.pico.spatial.ui.platform.containers.OpenStageResult
import ink.tooru.bicobico.player.ViewAngle
import ink.tooru.bicobico.player.AudioMode
import ink.tooru.bicobico.player.PictureFit
import ink.tooru.bicobico.player.videoRect
import ink.tooru.bicobico.player.PlayerSize
import ink.tooru.bicobico.player.PlayerHeightProfile
import com.pico.spatial.ui.foundation.layout.zOffset
import ink.tooru.bicobico.player.VideoPanel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun WindowContainerScope.WatchPage(source: Clip, storage: String, panels: PlayerPanels, opts: PlaybackOptions,
    navigation: HomeNavigation, feed: WatchFeed?, singlePreview: VideoPreview?, open: (Clip) -> Unit, record: (Clip) -> Unit) {
    val account = LocalAccount.current
    val ownerRevision = remember { account.revision }
    val framing = remember { VideoFraming() }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(storage, Context.MODE_PRIVATE) }
    val preview = (feed?.currentPreview ?: singlePreview)?.takeIf { it.source.key == source.key }
    var previousAspect by remember {
        mutableFloatStateOf(preview?.aspect ?: source.videoAspect
            ?: prefs.getFloat("lastAspect",16f / 9f))
    }
    var volume by opts.volume
    var detail by remember { mutableStateOf<Detail?>(null) }
    var cachedSubtitles by remember(account.revision) { mutableStateOf<PartSubtitles?>(null) }
    var cachedChapters by remember { mutableStateOf<PartChapters?>(null) }
    var infoError by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val resolutionKey = if (source.live) "liveResolution" else "resolution"
    var quality by remember { mutableIntStateOf(prefs.getInt(resolutionKey,if (source.live) 10000 else 80)) }
    var trackOptions by remember { mutableStateOf(emptyList<Int>()) }
    var remaining by remember { mutableStateOf(emptyList<Stream>()) }
    var previousMarks by remember { mutableStateOf(emptyList<VideoMark>()) }
    var previousQuality by remember { mutableIntStateOf(0) }
    var progressive by remember { mutableStateOf(false) }
    var qualityNotice by remember { mutableStateOf("") }
    var stream by remember { mutableStateOf<Stream?>(null) }
    var convert by remember { mutableStateOf(opts.convert) }
    var markedCid by remember { mutableStateOf<Long?>(null) }
    var conversionFailed by remember { mutableStateOf(false) }
    var autoplay by remember { mutableStateOf(true) }
    var muted by opts.muted

    var fallback by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var streamError by remember { mutableStateOf<String?>(null) }
    var start by remember { mutableLongStateOf(0L) }
    val dan by opts.dan
    val alpha by opts.alpha
    val size by opts.font
    val rows by opts.lines
    val emoteCatalog = remember {
        context.resources.openRawResource(R.raw.bili_emotes).bufferedReader().useLines(::readBulletEmotes)
    }
    var chat by remember { mutableStateOf<List<Comment>>(emptyList()) }
    var chatRequest by remember { mutableIntStateOf(0) }
    var roomError by remember { mutableStateOf<String?>(null) }
    var recommendations by remember { mutableStateOf<List<Clip>>(emptyList()) }
    var recLoading by remember { mutableStateOf(true) }
    var recError by remember { mutableStateOf(false) }
    val clip = detail?.clip ?: source
    val defaultFormat = VideoFormat.default(clip.panorama || markedCid == clip.cid)
    var format by remember(clip.key,defaultFormat) { mutableStateOf(defaultFormat) }
    val viewState = remember(clip.key,format.vr) { mutableStateOf(ViewAngle()) }
    val stereo = convert && !format.render
    val overlayOpacity = opts.danmakuOpacity(stereo)
    val videoActions = rememberVideoActions(clip,reload)
    // Scope the label to the actual window content, not the last selection kept for restoration.
    val playingTitle = listOfNotNull(detail?.info?.title,clip.title)
        .map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(" · ")
    WindowName(if (clip.live) "直播" else "播放器",playingTitle)
    DisposableEffect(navigation,clip,playingTitle,source) {
        navigation.playingClip = clip.copy(
            title = playingTitle.ifEmpty { if (clip.live) "直播" else "视频" },
            cover = clip.cover.ifBlank { source.cover },
            author = clip.author.ifBlank { source.author }
        )
        onDispose { navigation.playingClip = null }
    }

    LaunchedEffect(reload) {
        infoError = null
        try {
            // Coalesce rapid next/previous taps before starting detail and stream requests.
            if (feed != null && detail == null) delay(220)
            val prepared = if (detail == null && reload == 0) preview?.await() else null
            val loaded = prepared ?: Bili.details(detail?.clip ?: source)
            if (detail == null) loaded.clip.videoAspect?.let { previousAspect = it }
            if (detail == null && !source.live) {
                val (selected,position) = account.progress.resolve(ownerRevision,source,loaded,prefs) { part,data ->
                    if (data.optJSONObject("options")?.optBoolean("is_360") == true || data.optBoolean("is_360"))
                        markedCid = part.cid
                    cachedSubtitles = PartSubtitles(part.cid,subtitleTracks(data))
                    if (opts.timeline.chapters && part.episode == 0L) {
                        cachedChapters = PartChapters(part.bvid,part.cid,parseChapters(data))
                    }
                }
                selected.clip.videoAspect?.let { previousAspect = it }
                start = position
                if (position > 0) qualityNotice = "已从 ${timeLabel(position/1000)} 继续播放"
                detail = selected
            } else detail = loaded
        }
        catch (e: Exception) { infoError = e.readable(); recLoading = false }
    }
    LaunchedEffect(detail?.clip?.key, quality, attempt, progressive, account.checking) {
        if (account.checking) return@LaunchedEffect
        val c = detail?.clip ?: return@LaunchedEffect
        streamError = null
        try {
            val sources = Bili.playback(c,quality,account,progressive,previousMarks)
            val loaded = sources.tracks.first()
            remaining = sources.tracks.drop(1)
            if (loaded.audio != null) trackOptions = loaded.options
            stream = loaded.copy(options = (loaded.options + trackOptions).distinct())
            if (c.live && attempt > 0 && loaded.quality != quality)
                qualityNotice = "当前直播画质为 " + (loaded.labels[loaded.quality] ?: liveQualityLabel(loaded.quality))
            if (!c.live && !progressive && (sources.reason != QualityReason.MISSING || attempt > 0))
                previousQuality = quality
        }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { streamError = e.readable() }
    }
    var relatedRequest by remember { mutableIntStateOf(0) }
    val requestRelated = feed == null || panels.left == "相关视频"
    LaunchedEffect(detail?.clip?.key,relatedRequest,reload,requestRelated) {
        if (detail == null || !requestRelated) return@LaunchedEffect
        recError = false
        recLoading = true
        recommendations = try {
            if (clip.live) account.liveDirectory()[LIVE_HOME].orEmpty().filterNot { it.room == clip.room }
                .sortedByDescending { it.tag == clip.tag }
            else Bili.related(clip)
        }
        catch (e: Exception) { e.readable(); recError = true; emptyList() }
        if (recommendations.isEmpty()) {
            recError = true
            try {
                recommendations = if (clip.live) Bili.related(clip)
                else if (clip.cinema) account.cinemaPage(CinemaCategory.ALL,emptyMap(),1).filterNot { it.season == clip.season }
                else if (clip.season > 0) Bili.catalog(Channel.SERIES).filterNot { it.season == clip.season }
                else Bili.catalog(Channel.HOT).filterNot { it.bvid == clip.bvid }
            } catch (failure: Exception) { failure.readable() }
        }
        recLoading = false
    }
    LaunchedEffect(detail?.clip?.room,chatRequest,account.revision) {
        val room = detail?.clip?.room?.takeIf { it > 0 } ?: return@LaunchedEffect
        roomError = "正在连接直播弹幕…"
        var retries = 0
        var logged = false
        fun addChat(messages: List<Comment>) {
            val resolved = messages.map { it.copy(emotes = bulletEmotes(it.message,emoteCatalog,it.emotes)) }
            chat = mergeChat(chat,resolved,android.os.SystemClock.elapsedRealtime())
        }
        suspend fun history() {
            try { addChat(Bili.liveChat(room)) } catch (e: Exception) { e.readable() }
        }
        launch { history() }
        while (true) {
            try {
                account.liveMessages(room,retries).collect { event ->
                    retries = 0
                    if (event.messages.isEmpty()) {
                        roomError = null
                        android.util.Log.i("BiCoBiCo","Live chat connected")
                    } else {
                        if (!logged) android.util.Log.i("BiCoBiCo","Live chat incoming count=${event.messages.size}")
                        logged = true
                        addChat(event.messages)
                    }
                }
            } catch (e: Exception) {
                roomError = e.readable() + " · 下拉重连"
                android.util.Log.i("BiCoBiCo","Live chat unavailable: ${e.javaClass.simpleName}")
                if (e is ServiceError || e is SignedOut) {
                    while (true) { delay(12000); history() }
                }
            }
            delay(minOf(30000L,3000L shl minOf(retries++,4)))
            history()
        }
    }
    val input = stream
    var audioFailed by remember(attempt) { mutableStateOf(false) }
    val audioMode = if (audioFailed) AudioMode.OFF else opts.audioMode
    var cdnPreference by remember(clip.key) {
        mutableIntStateOf(if (prefs.getBoolean("originalCdn",false)) ink.tooru.bicobico.player.CDN_ORIGINAL
            else ink.tooru.bicobico.player.CDN_AUTO)
    }
    var lastRefresh by remember(clip.key,attempt) { mutableStateOf<Long?>(null) }
    var refreshRevision by remember { mutableIntStateOf(0) }
    val selectedLine = if (cdnPreference > (input?.videoBackup?.size ?: 0)) ink.tooru.bicobico.player.CDN_AUTO else cdnPreference
    val routes = remember(input,selectedLine,refreshRevision) { ink.tooru.bicobico.player.StreamRoutes() }
    var outputRevision by remember { mutableIntStateOf(0) }
    val session = remember(input, fallback, attempt, outputRevision, audioMode, format, routes) {
        input?.let { Playback(context.applicationContext, source.live,
            fallback || stereo || format.render || it.audio != null || audioMode != AudioMode.OFF,
            stereo, autoplay, audioMode, format, viewState, routes,selectedLine).also { next ->
            next.aspect = if (it.width > 0 && it.height > 0) it.width.toFloat() / it.height else previousAspect
            next.volume = volume
            next.muted = muted
            next.speed = if (source.live) 1f else opts.normalSpeed
        } }
    }
    SideEffect {
        session?.pauseOnInput = opts.pauseOnInput
        session?.locked = panels.locked
    }
    LaunchedEffect(session,stereo,opts.tuning,opts.flip,opts.edgeBlur,opts.edgeFeather,opts.brightness,opts.depthMode) {
        if (session != null && (stereo || format.split)) session.stereoOptions(opts.tuning,stereo && opts.flip,opts.edgeBlur,opts.edgeFeather,opts.brightness,opts.depthMode)
    }
    LaunchedEffect(session?.volume,session?.muted) {
        if (session != null) {
            volume = session.volume
            muted = session.muted
        }
    }
    LaunchedEffect(opts.convert,opts.audioMode,opts.normalSpeed,opts.pauseOnInput,opts.tuning,opts.flip,opts.edgeBlur,opts.edgeFeather,opts.holdSpeed,opts.depthMode,
        opts.stereoDanmaku,opts.danDuration,opts.spatialDan,opts.danStyle,opts.autoNext,opts.tiltEnabled,opts.tiltDegrees,opts.playerBarTiltDegrees,
        opts.brightness,volume,muted,dan,alpha,size,rows,opts.timeline) {
        delay(140)
        opts.save()
    }
    DisposableEffect(opts) { onDispose { opts.save() } }
    val (archive,segmentCount) = rememberBulletArchive(clip,session,start,emoteCatalog,dan)
    val bullets = archive.items
    val bulletError = archive.failed
    val progress = remember(session) { ProgressClock() }
    val watchTime = remember(feed,source.key) { feed?.let { FeedWatchTime() } }
    // Exiting the feed can keep the same session and its disposal callback.
    val currentWatchTime by rememberUpdatedState(watchTime)
    val historySeconds by rememberUpdatedState(feed?.historySeconds ?: 0)
    fun localRecord(ms: Long?) {
        record(clip.copy(historyMs = ms,viewedAt = System.currentTimeMillis()/1000))
    }
    fun checkpoint(force: Boolean, closing: Boolean = false) {
        if (session == null || clip.live) return
        val now = android.os.SystemClock.elapsedRealtime()
        val playing = session.ready && session.playing && !session.ended && !closing
        val enabled = currentWatchTime?.allows(historySeconds,playing,now) != false
        if (!session.ready) return
        progress.update(session.playing,session.ended,session.position,now,force,
            { ms -> localRecord(if (session.ended) -1L else ms) },
            { seconds -> account.progress.report(ownerRevision,clip,seconds) },enabled = enabled)
    }
    DisposableEffect(session) {
        onDispose {
            checkpoint(true,closing = true)
            session?.close()
        }
    }
    LaunchedEffect(session,session?.playing,session?.ended,session?.ready,session?.seekRevision,feed,historySeconds) {
        if (session?.playing == true && clip.live) localRecord(null)
        if (session == null || clip.live) return@LaunchedEffect
        if (!session.ready || !session.playing || session.ended) {
            checkpoint(true)
        } else while (true) {
            checkpoint(false)
            delay(1000)
        }
    }
    fun preservePlayback() {
        if (session != null) {
            if (!source.live && session.ready) start = if (session.ended) 0L else session.position
            previousAspect = session.aspect
            autoplay = session.playRequested || session.ended
            muted = session.muted
            volume = session.volume
        }
    }
    fun switchAudio(mode: AudioMode) {
        if (mode != audioMode) preservePlayback()
        audioFailed = false
        opts.audioMode = mode
    }
    fun switchStereo(enable: Boolean, failed: Boolean = false) {
        if (failed || input == null || session?.switchOutput(input,enable) != true) {
            preservePlayback()
            outputRevision++
        }
        if (!failed) opts.convert = enable
        if (enable) format = VideoFormat()
        convert = enable
        conversionFailed = failed
    }
    fun selectLine(next: Int) {
        if (next == cdnPreference) return
        preservePlayback()
        cdnPreference = next
        // Backup indices belong to this video only, never pin them to unrelated videos.
        prefs.edit().putBoolean("originalCdn",next == ink.tooru.bicobico.player.CDN_ORIGINAL).apply()
        lastRefresh = null
    }
    val networkError = session?.error != null && input?.audio != null && !source.live &&
        isNetworkFailure(session.errorCode,session.errorCause)
    var exhausted by remember(session) { mutableStateOf(false) }
    var manualRefresh by remember(session) { mutableIntStateOf(0) }
    LaunchedEffect(session, session?.error, manualRefresh) {
        if (networkError) {
            preservePlayback()
            session.stopFailedTrack()
            val now = android.os.SystemClock.elapsedRealtime()
            if (lastRefresh?.let { now-it < 60_000 } == true) {
                exhausted = true
                return@LaunchedEffect
            }
            session.recordAddressRefresh()
            try {
                val choices = Bili.playback(clip,input.quality,account).tracks
                val fresh = refreshedTrack(input,choices)
                if (fresh != null) {
                    lastRefresh = android.os.SystemClock.elapsedRealtime()
                    remaining = choices.dropWhile { it !== fresh }.drop(1)
                    stream = fresh.copy(options = (input.options + fresh.options).distinct())
                    refreshRevision++
                    return@LaunchedEffect
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
              catch (e: Exception) { e.readable() }
            exhausted = true
            return@LaunchedEffect
        }
        if (session?.error != null && session.audioMode != AudioMode.OFF) {
            preservePlayback()
            audioFailed = true
            return@LaunchedEffect
        }
        if (session?.projectionFailed == true && format.render) {
            preservePlayback()
            format = VideoFormat()
            convert = false
            qualityNotice = "视频投影不可用，已恢复平面播放"
            return@LaunchedEffect
        }
        if (session?.error != null && stereo) {
            switchStereo(false,true)
            return@LaunchedEffect
        }
        if (session?.error != null && input?.audio != null && !progressive) {
            if (session.position > 0) start = session.position
            previousAspect = session.aspect
            val next = remaining.firstOrNull()
            val reason = playbackFailure(session.errorCode,session.errorCause)
            qualityEvent(quality,input,next,reason,account.user,session.errorCode)
            if (previousQuality == 0) previousQuality = input.quality
            if (next != null) {
                remaining = remaining.drop(1)
                stream = next
            } else {
                previousMarks = input.marks
                stream = null
                progressive = true
            }
            return@LaunchedEffect
        }
        if (session?.error != null && fallback && source.live && input != null && input.videoBackup.isNotEmpty()) {
            stream = input.copy(url = input.videoBackup.first(),videoBackup = input.videoBackup.drop(1))
            return@LaunchedEffect
        }
        if (session != null && session.error != null && !fallback) {
            if (session.position > 0) start = session.position
            previousAspect = session.aspect
            fallback = true
        }
    }
    fun retry(q: Int = quality) {
        if (session != null && session.ready) {
            if (!source.live) start = if (session.ended) 0L else session.position
            previousAspect = session.aspect
            autoplay = session.continuePlaying || session.ended || session.error != null
            muted = session.muted
        }
        if (q != quality) prefs.edit().putInt(resolutionKey,q).apply()
        qualityNotice = ""
        remaining = emptyList()
        previousMarks = emptyList()
        previousQuality = 0
        trackOptions = emptyList()
        stream = null; progressive = false; fallback = false; quality = q; attempt++
        if (detail == null) reload++
    }
    // Recoverable errors are handled above. Never flash the terminal retry panel between players.
    val recovering = if (networkError) !exhausted else session?.error != null && (session.audioMode != AudioMode.OFF || stereo ||
        (input?.audio != null && !progressive) || !fallback || (source.live && input?.videoBackup?.isNotEmpty() == true))
    val failure = infoError ?: streamError ?: if (networkError && exhausted) "当前线路无法稳定播放，请重试或选择较低画质"
        else session?.error?.takeUnless { recovering }
    val active = session?.ready == true && !recovering && failure == null
    LaunchedEffect(session,active) {
        if (active && !source.live && input != null) {
            downgradeNotice(previousQuality,input.quality)?.let { qualityNotice = it }
            previousQuality = input.quality
        }
    }
    val timeline = rememberVideoTimeline(detail,input,cachedChapters,opts.timeline,opts.communitySources,
        session?.duration ?: 0L,reload)
    val marks = rememberPlayerMarks(session,timeline,panels.locked,clip.key)
    LaunchedEffect(conversionFailed) { if (conversionFailed) { delay(6000); conversionFailed = false } }

    LaunchedEffect(qualityNotice,active) { if (active && qualityNotice.isNotBlank()) { delay(4000); qualityNotice = "" } }
    val sourceAspect = session?.displayAspect ?: format.aspect(previousAspect)
    val aspect = framing.ratio.resolve(sourceAspect)
    val focused = panels.focused
    val density = LocalDensity.current
    val profile = PlayerHeightProfile.select(aspect,feed != null)
    var pictureHeight by remember(prefs,profile.key) {
        val saved = prefs.getInt(profile.key,0).takeIf { it > 0 }
        val restored = PlayerHeightProfile.restore(profile,saved)
        if (saved != null && saved != restored) prefs.edit().putInt(profile.key,restored).apply()
        mutableIntStateOf(restored)
    }
    val layout = PlayerSize.fit(panels.focusHeight ?: pictureHeight,aspect)
    val portrait = sourceAspect < 1f || aspect < 1f
    val multiLine = feed != null || (opts.multiLineControls && !portrait)
    val controls = layout.controlsFor(portrait)
    val stacked = multiLine && !panels.locked
    val belowPicture = stacked || (portrait && !panels.locked)
    var barSize by remember { mutableStateOf(IntSize.Zero) }
    val barWidth = with(density) { barSize.width.toDp().value.roundToInt() }
    val barHeight = with(density) { barSize.height.toDp().value.roundToInt() }
    val sideHeight = layout.sideHeight(barWidth,barHeight,belowPicture)
    // Persist the last accepted size even when another clip is opened immediately after a drag.
    DisposableEffect(prefs,profile.key) {
        onDispose { prefs.edit().putInt(profile.key,pictureHeight).apply() }
    }
    val minimum = PlayerSize.fit(PlayerSize.MIN,aspect)
    val maximum = PlayerSize.fit(PlayerSize.MAX,aspect)
    val bounds = Modifier.windowConstraints(minWidth = minimum.windowWidth.dp, minHeight = minimum.windowHeight.dp,
        maxWidth = maximum.windowWidth.dp, maxHeight = maximum.windowHeight.dp)
    // PICO opens a registered container at its default size. Keep its content
    // transparent until the first requested size is measured or the system times out.
    var opening by remember { mutableStateOf(feed == null && !source.live) }
    val canSize = !opening || source.videoAspect != null || preview?.aspect != null ||
        detail?.clip?.videoAspect != null || stream != null || failure != null
    // System drags are observed below. Only explicit mode or aspect changes request a resize.
    LaunchedEffect(aspect,focused,profile,canSize) {
        if (!canSize) return@LaunchedEffect
        val sent = with(density) {
            SpatialContainerUtils.resizeCurrentWindowContainer(context,layout.windowWidth.dp.roundToPx(),layout.windowHeight.dp.roundToPx())
        }
        android.util.Log.i("BiCoBiCo","Player fit ${layout.width}x${layout.height} dp, sent=$sent")
    }
    if (opening && failure != null) SideEffect { opening = false }
    if (opening && failure == null) {
        LaunchedEffect(canSize) {
            delay(if (canSize) 500L else 600L)
            opening = false
        }
        BoxWithConstraints(if (canSize) bounds.fillMaxSize() else Modifier.fillMaxSize()) {
            if (canSize && layout.matchesWindow(maxWidth.value,maxHeight.value)) {
                SideEffect { opening = false }
            }
        }
        return
    }
    val parts = detail?.parts.orEmpty()
    val currentIndex = parts.indexOfFirst { it.key == clip.key }
    val nextPart = if (currentIndex >= 0) parts.getOrNull(currentIndex+1) else null

    val previousPart = parts.getOrNull(currentIndex - 1)
    val showParts = parts.size > 1 && currentIndex >= 0
    val navigationButtons = when {
        clip.live || !multiLine -> null
        feed != null -> PlayerNavigation(
            previous = if (feed.queue.history.size > 1) feed::back else null,
            next = if (feed.queue.upcoming.isNotEmpty()) ({ feed.advance() }) else null
        )
        showParts -> PlayerNavigation(
            previous = previousPart?.let { part -> { open(part.copy(explicitPart = true)) } },
            next = nextPart?.let { part -> { open(part.copy(explicitPart = true)) } }
        )
        else -> null
    }
    val playlist = detail?.playlist
    val queue = playlist?.videos.orEmpty()
    val queueIndex = remember(queue,clip.bvid) { queue.indexOfFirst { it.bvid == clip.bvid } }
    val nextClip = if (feed != null) feed.queue.upcoming.firstOrNull() else nextPart ?: queue.getOrNull(queueIndex+1)
    val autoNext = if (feed != null) feed.automatic && !feed.editing else opts.autoNext
    LaunchedEffect(session,session?.ended,autoNext,nextClip?.key,feed) {
        if (session?.ended == true && autoNext && nextClip != null && !clip.live) {
            delay(900)
            if (!session.ended) return@LaunchedEffect
            if (feed == null) open(if (nextPart != null) nextClip.copy(explicitPart = true) else nextClip)
            else if (feed.queue.current == source && !feed.editing && feed.automatic) feed.advance(nextClip)
        }
    }
    val qualityMenu: @Composable () -> Unit = {
        val inset = if (stacked) layout.stackedMenuInset(barWidth).dp else null
        QualityMenu(input,active,source.live,inset) { retry(it) }
    }
    val stageNavigator = LocalSpatialNavigator.current
    val stageScope = rememberCoroutineScope()
    val immersive = session?.immersive == true
    // The popup outlives a format switch, but each switch replaces the decoder and texture.
    val currentSession by rememberUpdatedState(session)
    var restoreStageHome by remember { mutableStateOf<(() -> Boolean)?>(null) }
    fun restoreHome() {
        val restore = restoreStageHome ?: return
        restoreStageHome = null
        if (!restore()) android.util.Log.w("BiCoBiCo","Could not restore home container")
    }
    fun toggleStage() {
        val current = currentSession ?: return
        stageScope.launch {
            if (current !== currentSession) return@launch
            if (PanoramaStage.owner === current) {
                // PICO can only restore a minimized container while its stage is open.
                val bringPlayerForward = restoreStageHome != null
                restoreHome()
                stageNavigator.closeStage()
                PanoramaStage.clear(current)
                if (bringPlayerForward && currentSession === current) {
                    stageNavigator.openWindowContainer(PLAYER_WINDOW,"active")
                }
            } else if (current.ready && current.format.vr && PanoramaStage.owner == null) {
                PanoramaStage.owner = current
                val result = runCatching { stageNavigator.openStage(PANORAMA_STAGE,StageStyle.Full) }
                android.util.Log.i("BiCoBiCo","Open panorama "+result)
                if (result.getOrNull() !is OpenStageResult.Allowed) {
                    PanoramaStage.clear(current)
                    qualityNotice = "无法进入全景，已保留画布播放"
                }
            }
        }
    }
    DisposableEffect(immersive) {
        // Hiding only the Android view leaves its system handle in Full Space.
        val home = navigation.homeWindow.takeIf { immersive }
        val minimized = home?.minimizeContainer?.invoke() == true
        if (minimized) restoreStageHome = home?.restoreContainer
        val fallback = home.takeIf { !minimized && !account.autoHideHome }
        fallback?.hide()
        onDispose {
            restoreHome()
            fallback?.restore()
        }
    }
    DisposableEffect(session) {
        onDispose {
            if (session != null && PanoramaStage.owner === session) {
                restoreHome()
                PanoramaStage.clear(session)
                stageScope.launch(kotlinx.coroutines.NonCancellable) { stageNavigator.closeStage() }
            }
        }
    }
    LaunchedEffect(session,immersive) {
        if (session != null && !immersive && session.stageFormat != format && session.format == format) {
            preservePlayback()
            format = session.stageFormat
        }
    }
    val formatTool: @Composable () -> Unit = {
        var formatOpen by remember(clip.key,panels.locked) { mutableStateOf(false) }
        val compact = portrait || !LocalPlayerBar.current
        Box {
            Tool(R.drawable.ic_video_format,"视频类型",active,format.render || formatOpen) { formatOpen = true }
            if (formatOpen) PlayerPopup {
                FormatPopup(format,session,compact,{ formatOpen = false },{ toggleStage() }) { choice ->
                    if (choice == null) session?.look(ViewAngle())
                    val next = choice ?: defaultFormat
                    if (next != format) {
                        preservePlayback()
                        format = next
                    }
                }
            }
        }
    }
    // The settings panel and the bar can both contain these shortcuts.
    // Only the portrait bar needs to hoist its popup to the picture.
    var portraitStereoOpen by remember(portrait,panels.locked,active,immersive) { mutableStateOf(false) }
    val stereoTool: @Composable () -> Unit = {
        val bar = LocalPlayerBar.current
        val onPicture = portrait && bar
        var localOpen by remember(panels.locked,active,portrait) { mutableStateOf(false) }
        val stereoOpen = if (onPicture) portraitStereoOpen else localOpen
        fun setOpen(value: Boolean) {
            if (onPicture) portraitStereoOpen = value else localOpen = value
        }
        Box {
            StereoButton(active,stereo,stereoOpen,{ setOpen(true) }) {
                setOpen(false)
                switchStereo(it)
            }
            if (localOpen) PlayerPopup {
                StereoPopup(active,stereo,opts,!bar,{ localOpen = false }) { switchStereo(it) }
            }
        }
    }
    val danTool: @Composable () -> Unit = { DanmakuTool(opts,stereo) }
    val settingsVisible = if (focused) panels.focusSettings else panels.settingsOpen
    fun setSettings(open: Boolean) {
        if (focused) panels.focusSettings = open else panels.settingsOpen = open
    }
    val subtitles = rememberSubtitles(detail?.clip,cachedSubtitles,settingsVisible && panels.settingsTab == 0,prefs)
    val settingsContent: @Composable () -> Unit = {
        var communityOpen by remember(panels.settingsTab,clip.live,panels.locked,settingsVisible) { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            if (communityOpen) {
                Row(Modifier.fillMaxWidth().height(54.dp),verticalAlignment = Alignment.CenterVertically) {
                    BackButton { communityOpen = false }
                    Box(Modifier.weight(1f),contentAlignment = Alignment.Center) {
                        Text("来源与类型",color = primary,fontSize = 18.sp,fontWeight = FontWeight.Medium)
                    }
                    Tool(R.drawable.ic_cross,"关闭播放与弹幕设置") { setSettings(false) }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CommunitySettings(opts)
                }
                return@Column
            }
            val categories = settingsTabs.indices.toList()
            val motion = rememberPanelMotion(categories,panels.settingsTab) { panels.settingsTab = it }
            Row(Modifier.fillMaxWidth().height(54.dp),verticalAlignment = Alignment.CenterVertically) {
                Tool(R.drawable.ic_cross,"关闭播放与弹幕设置") { setSettings(false) }
                SettingsTabs(panels,motion,Modifier.weight(1f))
            }
            PanelPager(categories,motion,
                enabled = !panels.locked) { category ->
                if (category == INFO_TAB) {
                    PlaybackInfoPanel(clip,playingTitle,quality,input,session,Modifier.weight(1f))
                    return@PanelPager
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (category == 0 && !clip.live && !multiLine && !controls.showTimeline) Timeline(session, width = 296)
                    if (category == 0 && !clip.live && !controls.showSkips) {
                        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceEvenly) {
                            Tool(R.drawable.ic_skip_back_10,"后退 10 秒",active) { session?.seek(session.position - 10000) }
                            Tool(R.drawable.ic_skip_forward_10,"前进 10 秒",active) { session?.seek(session.position + 10000) }
                        }
                    }
                    if (category == 0 && !controls.showExtras) Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceEvenly) {
                        stereoTool()
                        formatTool()
                        VolumeTool(session,active)
                        danTool()
                    }
                    if (conversionFailed) Text("实时转换不可用，已恢复 2D", color = pink)
                    if (category == 0 && !clip.live) SubtitleSettings(subtitles)
                    PlaybackSettings(panels,category,framing,session,clip.live,opts,stereo,active,{ switchStereo(it) },::switchAudio,
                        input,selectedLine,::selectLine,
                        feed,openCommunitySettings = { communityOpen = true })
                    if (category == 1 && (bulletError || (active && dan && !clip.live && archive.ready && bullets.isEmpty())))
                        SettingHint(if (bulletError) "弹幕暂不可用" else "当前分段暂无弹幕",Modifier.padding(horizontal = 4.dp))
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (active && marks != null && !panels.locked) {
            val noticeTop = if (immersive || barHeight <= 0) 36.dp
                else (layout.barBottom(barHeight,belowPicture) - layout.windowHeight + 16).dp
            SkipNotice(session,marks,maxWidth,noticeTop)
        }
        if (!immersive && active && marks != null && session.duration > 0 && timeline.showTopBar) {
            TopTimeline(session,timeline,marks,maxWidth,panels.locked,opts.showTopLabels)
        }
    }

    val commentScope = rememberCoroutineScope()
    val commentState = remember { Replies(commentScope).apply { newest = panels.newest } }
    val descending = panels.descending
    val ordered = remember(parts,descending) { if (descending) parts.asReversed() else parts }
    val suggestions = recommendations.filterNot { it.key in account.hidden || "mid:${it.mid}" in account.hidden }
    val sections = listOfNotNull("简介","章节".takeIf { timeline.showChapterTab },
        "选集".takeIf { parts.size > 1 },"相关视频")
    val leftTab = panels.leftTab(parts.size > 1).takeIf { it in sections } ?: "简介"
    if (!focused && !immersive) PlayerSideWindow(SubwindowPlacement.Left,opts.panelTilt,sideHeight) {
        if (panels.settingsOpen) {
            settingsContent()
        } else if (videoActions.previewCard) {
            val info = detail?.info
            Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                key(clip.key,clip.cid) {
                    ShareCardPreview(clip.copy(
                        title = info?.title.orEmpty().ifBlank { clip.title },
                        face = info?.avatar.orEmpty().ifBlank { clip.face },
                        danmaku = info?.danmaku ?: clip.danmaku
                    )) { videoActions.previewCard = false }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                val motion = rememberPanelMotion(sections,leftTab) { panels.left = it }
                Row(Modifier.fillMaxWidth().height(48.dp).tabIndicator(motion).panelSwipe(sections,leftTab) { panels.left = it }) {
                    sections.forEachIndexed { index,name ->
                        val label = if (name != "相关视频") name else when {
                            feed != null && sections.size >= 4 -> "相关"
                            clip.live -> "相关直播"
                            clip.cinema -> "相关影视"
                            clip.season > 0 -> "相关番剧"
                            else -> name
                        }
                        val weight = when {
                            name == "相关视频" && label != "相关" -> 1.45f
                            else -> 1f
                        }
                        PlayerTab(label,leftTab == name,motion,index,Modifier.weight(weight)) { panels.left = name }
                    }
                }
                PanelPager(sections,motion) { section ->
                    if (section == "章节") {
                        ChapterList(session,timeline.chapters,panels.locked)
                    } else PullRefresh(refresh = { reload++ }) {
                        LazyColumn(Modifier.fillMaxSize(),state = refreshList(),contentPadding = PaddingValues(bottom = 18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (section == "简介") item {
                                Column(Modifier.padding(top = 12.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    VideoDetails(clip, detail?.info,videoActions,session,loadTags = feed == null) { navigation.searchTag(context,it) }
                                    if (clip.season > 0) FollowSeason(account,clip.season,clip.cinema)
                                }
                            }
                            if (section == "选集" && ordered.size > 1) {
                                item {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Section("选集 · ${parts.size}")
                                        Spacer(Modifier.weight(1f))
                                        Tool(if (descending) R.drawable.ic_list_sort_up else R.drawable.ic_list_sort_down,
                                            if (descending) "正序" else "倒序") { panels.descending = !descending }
                                    }
                                }
                                items(ordered) { part ->
                                    Text(part.title, color = if (clip.key == part.key) pink else primary,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp)
                                            .choiceTarget(clip.key == part.key,RoundedCornerShape(13.dp)) { if (!panels.locked) open(part.copy(explicitPart = true)) }.padding(10.dp,8.dp), fontSize = 16.sp, lineHeight = 22.sp)
                                }
                            }
                            if (section == "相关视频") {
                                item { Section(when { clip.live -> "相关直播"; clip.cinema -> "相关影视"; recError -> "热门推荐"; clip.season > 0 -> "相关番剧"; else -> "相关推荐" }) }
                                if (suggestions.isEmpty()) item {
                                    when {
                                        recLoading -> Text("正在查找相关内容…",color = secondary)
                                        recError || infoError != null -> Notice("推荐暂不可用") { reload++ }
                                        else -> Notice("暂无相关推荐") { relatedRequest++ }
                                    }
                                }
                                items(suggestions.take(12)) { item -> Related(item) { if (!panels.locked) open(item) } }
                            }
                        }
                    }
                }
            }
        }
    }
    BoxWithConstraints(bounds.fillMaxSize()) {
        val measured = PlayerSize.fit(PlayerSize.pictureHeight(maxHeight.value.roundToInt()),aspect)
        LaunchedEffect(aspect,profile,maxWidth,maxHeight) {
            // Ignore intermediate dimensions from the previous video while PICO changes the aspect.
            val windowWidth = maxWidth.value.roundToInt()
            val windowHeight = maxHeight.value.roundToInt()
            // Narrow videos can have transparent side margins imposed by the 320 dp system minimum.
            if (abs(measured.windowHeight - windowHeight) <= 2 &&
                (abs(measured.windowWidth - windowWidth) <= 3 ||
                 (measured.width <= windowWidth && aspect < 1f && windowWidth <= windowHeight))) {
                if (focused) panels.focusHeight = measured.height else pictureHeight = measured.height
                delay(250)
                if (!focused) prefs.edit().putInt(profile.key,measured.height).putFloat("lastAspect",sourceAspect).apply()
                android.util.Log.i("BiCoBiCo","Player measured ${measured.width}x${measured.height} dp, window ${windowWidth}x${windowHeight}")
            }
        }
        // The transparent space below the picture still receives gaze pinches
        // ahead of a tilted Augment. Measure after padding to exclude it from input.
        val pictureInput = if (belowPicture && !immersive) {
            val view = LocalView.current
            DisposableEffect(view) {
                onDispose { view.rootSurfaceControl?.setTouchableRegion(null) }
            }
            remember(view) {
                Modifier.onSizeChanged { size ->
                    view.rootSurfaceControl?.setTouchableRegion(Region(0,0,size.width,size.height))
                }
            }
        } else Modifier
        Box(Modifier.fillMaxSize().padding(bottom = maxHeight * PlayerSize.TOOLBAR_FRACTION)
            .then(pictureInput).clip(RoundedCornerShape(22.dp))
            .background(if (active) Color.Transparent else Color.Black), contentAlignment = Alignment.Center) {
            if (input != null && session != null && failure == null) {
                key(session) {
                    // Window focus is independent of the player's full-screen focus mode.
                    val spatial = LocalSpatialContainerStateManager.current
                    val windowFocused = spatial.isFocused.value
                    val showOverlay = windowFocused || (spatial.isOnstage.value && spatial.isSighted.value)
                    Box(Modifier.aspectRatio(aspect).panoramaInput(session,panels.locked)) {
                        PlaybackGestures(session,clip,opts,panels.locked,timeline.chapters,bullets = { links ->
                            if (!immersive && overlayOpacity > 0f && showOverlay)
                                BulletLayer(session,bullets,chat,overlayOpacity,size,rows,opts.danDuration,windowFocused,opts.spatialDan,links,opts.danStyle)
                        }) {
                            if (!session.stereo && !format.vr && framing.fit == PictureFit.FIT) {
                                val rect = videoRect(session.displayAspect,aspect,framing.fit)
                                Canvas(Modifier.fillMaxSize()) {
                                    val dx = this.size.width*(1-rect.width)*.5f
                                    val dy = this.size.height*(1-rect.height)*.5f
                                    if (dx > 1) {
                                        drawRect(Color.Black,size = this.size.copy(width = dx))
                                        drawRect(Color.Black,androidx.compose.ui.geometry.Offset(this.size.width-dx,0f),this.size.copy(width = dx))
                                    }
                                    if (dy > 1) {
                                        drawRect(Color.Black,size = this.size.copy(height = dy))
                                        drawRect(Color.Black,androidx.compose.ui.geometry.Offset(0f,this.size.height-dy),this.size.copy(height = dy))
                                    }
                                }
                            }
                            VideoPanel(session,input,start,framing.fit,windowFocused)
                        }
                        if (showOverlay) subtitles.timeline?.let {
                            SubtitleLayer(session,it,Modifier.align(Alignment.BottomCenter).zOffset { 14.dp.toPx() })
                        }
                    }
                }
            }
            if (qualityNotice.isNotEmpty() && active) Text(qualityNotice, color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).zOffset { 16.dp.toPx() }.background(Color.Black.copy(.7f)).padding(12.dp))
            if (conversionFailed && active) Text("实时转换不可用，已恢复 2D", color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).zOffset { 16.dp.toPx() }.background(Color.Black.copy(.7f)).padding(12.dp))
            if (failure != null) Column(horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Text(failure, color = Color.White, fontSize = 20.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.background(Color.White.copy(.8f),androidx.compose.foundation.shape.CircleShape)) {
                        RefreshButton("重试播放") {
                            if (networkError) {
                                lastRefresh = null
                                exhausted = false
                                manualRefresh++
                            } else retry()
                        }
                    }
                    if (networkError) {
                        remaining.firstOrNull { it.quality < input.quality }?.let { lower ->
                            Text("改用 " + qualityLabel(lower.quality),color = Color.Black,fontSize = 16.sp,
                                modifier = Modifier.background(Color.White.copy(.85f),RoundedCornerShape(19.dp))
                                    .target(RoundedCornerShape(19.dp)) {
                                        lastRefresh = null
                                        remaining = remaining.dropWhile { it !== lower }.drop(1)
                                        stream = lower
                                    }.padding(horizontal = 16.dp,vertical = 9.dp))
                        }
                    }
                }
            } else if (!active) Text(if (networkError) "正在刷新播放地址…" else if (fallback) "正在尝试兼容播放…" else "正在加载视频…",
                color = Color.White, fontSize = 20.sp)
        }
    }
    // Keep the controls and their menus visually above the canvas.
    BoxWithConstraints(Modifier.fillMaxSize().zIndex(10f)) {
        key(maxWidth) {
            if (immersive) {
                com.pico.spatial.ui.design.windows.Toolbar {
                    if ((!active || session.recovering) && failure == null) LoadingTool()
                    else Tool(if (session.playing) R.drawable.ic_player_pause else R.drawable.ic_player_play,
                        if (session.playing) "暂停" else "播放") { session.toggle() }
                    if (!source.live) Timeline(session,300)
                    Box {
                        var formatOpen by remember(clip.key) { mutableStateOf(false) }
                        Tool(R.drawable.ic_video_format,"全景设置",selected = formatOpen) { formatOpen = true }
                        if (formatOpen) FormatPopup(session.stageFormat,session,portrait,
                            { formatOpen = false },{ toggleStage() }) { choice ->
                            if (choice == null) session.look(ViewAngle())
                            else session.changeStageFormat(choice)
                        }
                    }
                    Tool(R.drawable.ic_player_focus_exit,"退出全景",selected = true) { toggleStage() }
                }
            } else PlayerTools(session,active,source.live,controls,settings = settingsVisible,focused = focused,locked = panels.locked,
                stacked = stacked, belowPicture = belowPicture, onBarSize = { barSize = it },
                bottomTiltDegrees = opts.playerBarTiltDegrees,
                unlock = { panels.locked = false },
                toggleFocus = { panels.toggleFocus(pictureHeight,aspect) },
                reconnect = { retry() },toggleSettings = { setSettings(!settingsVisible) },
                settingsContent = settingsContent,subtitles = subtitles,navigation = navigationButtons,quality = qualityMenu,stereoTool = stereoTool,formatTool = formatTool,danTool = danTool,
                speedTool = { PlaybackSpeedTool(session,opts,active) },
                loading = (!active || session.recovering) && failure == null)
        }
        // The portrait toolbar extends under both side windows. Anchor to the picture instead.
        if (portrait && portraitStereoOpen) {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = maxHeight * PlayerSize.TOOLBAR_FRACTION)) {
                Box(Modifier.size(2.dp)) {
                    StereoPopup(active,stereo,opts,true,{ portraitStereoOpen = false }) { switchStereo(it) }
                }
            }
        }
    }
    if (!focused && !immersive) CommentPanel(clip, detail?.info?.replies, commentState, panels,tilt = opts.panelTilt,sideHeight = sideHeight,
        live = source.live, hasPlaylist = playlist != null || feed != null, player = session, queue = {
            if (feed != null) {
                FeedPlaylist(feed,panels.locked)
            } else if (playlist != null) {
                Section("${playlist.title} · ${queue.size} 个视频")
                LazyColumn(Modifier.fillMaxSize(),state = androidx.compose.foundation.lazy.rememberLazyListState(queueIndex.coerceAtLeast(0)),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(queue,key = { it.bvid }) { item ->
                        if (item.bvid == clip.bvid) Text("正在播放",color = pink,fontSize = 14.sp)
                        Related(item) { if (!panels.locked && item.bvid != clip.bvid) open(item) }
                    }
                }
            }
        },feedSettings = if (feed == null) null else ({
            if (panels.locked) Notice("解锁播放控制后可调整设置")
            else FeedSettings(feed,exit = { open(source) })
        }),danmaku = {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxWidth()) {
                    if (source.live) {
                        Text(roomError ?: "实时聊天", color = secondary, fontSize = 15.sp,
                            modifier = Modifier.padding(vertical = 8.dp))
                        PullRefresh(refresh = { chatRequest++ }) {
                            LazyColumn(state = refreshList()) {
                                // Keep the live edge pinned, but preserve the visible message when reading back.
                                item(key = "live-edge") { Spacer(Modifier.height(1.dp)) }
                                items(chat.asReversed(),key = { it.chatSequence }) { Reply(it) }
                                if (chat.isEmpty() && roomError == null) item { Notice("等待新的直播弹幕…") }
                            }
                        }
                    } else BulletTimeline(session,archive,segmentCount)
                }
                DanmakuComposer(clip,session) { posted ->
                    if (!source.live) archive.add(posted)
                }
            }
        })
}

@Composable internal fun Section(title: String) {
    Text(title, color = primary, fontWeight = FontWeight.Bold, fontSize = 19.sp, modifier = Modifier.padding(vertical = 5.dp))
}

@Composable internal fun Related(c: Clip, enabled: Boolean = true, click: () -> Unit) {
    val preview = rememberPreviewFocus(c.key)
    Column(Modifier.fillMaxWidth().background(primary.copy(.045f),RoundedCornerShape(16.dp)).padding(9.dp)) {
        Row(Modifier.fillMaxWidth().previewFocus(preview).then(if (enabled) Modifier.target(click) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            VideoCover(c,preview,Modifier.fillMaxWidth(.36f).aspectRatio(1.6f).clip(RoundedCornerShape(10.dp)),320)
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(c.title, color = primary, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val stats = listOfNotNull(c.duration.takeIf { it > 0 }?.let { timeLabel(it) },
                    c.views.takeIf { it > 0 }?.let { countLabel(it) + if (c.live) " 人气" else " 播放" },
                    c.danmaku?.let { countLabel(it) + " 弹幕" }).joinToString(" · ")
                if (stats.isNotEmpty()) Text(stats, color = secondary, fontSize = 13.sp)
            }
        }
        if (c.episode == 0L) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(c.author,Modifier.weight(1f).cardAuthor(c.mid),color = secondary,fontSize = 15.sp,
                maxLines = 1,overflow = TextOverflow.Ellipsis)
            MoreMenu(c)
        }
    }
}

@Composable
private fun FollowSeason(account: Account, season: Long, cinema: Boolean) {
    val scope = rememberCoroutineScope()
    var followed by remember(season) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    LaunchedEffect(account.revision, season) {
        if (account.user != null) try {
            val info = account.get("/pgc/view/web/season/user/status?season_id=$season")
            followed = info.optInt("follow") == 1
        } catch (e: Exception) { e.readable() }
    }
    val action = if (cinema) "追剧" else "追番"
    Action(if (followed) "取消$action" else action, !followed, !busy) {
        busy = true
        scope.launch {
            try {
                val verb = if (followed) "del" else "add"
                account.submit("/pgc/web/follow/$verb",mapOf("season_id" to season.toString()))
                followed = !followed
                status = ""
            } catch (e: Exception) { status = e.readable() }
            finally { busy = false }
        }
    }
    if (status.isNotEmpty()) Text(status,color = secondary,fontSize = 16.sp)
}
