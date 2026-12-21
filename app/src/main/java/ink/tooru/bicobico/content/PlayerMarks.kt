package ink.tooru.bicobico.content

import androidx.compose.runtime.*
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.*
import kotlinx.coroutines.delay

@Composable
internal fun rememberVideoTimeline(detail: Detail?, stream: Stream?, cached: PartChapters?,
                                   options: TimelineOptions, sources: List<CommunitySource>,
                                   duration: Long, reload: Int): VideoTimeline {
    val account = LocalAccount.current
    val clip = detail?.clip?.takeUnless { it.live || it.cid <= 0 }
    val id = clip?.key
    val chaptersEnabled = options.chapters && clip?.episode == 0L
    var chapters by remember(id,chaptersEnabled,reload) { mutableStateOf(emptyList<VideoMark>()) }
    LaunchedEffect(id,chaptersEnabled,reload) {
        if (clip != null && chaptersEnabled) {
            chapters = try {
                chaptersFor(clip,cached.takeIf { reload == 0 },account::playerData)
            } catch (e: Exception) { e.readable(); emptyList() }
        }
    }

    val groups = remember(sources,options.community.enabled) {
        lookupGroups(enabledEndpoints(sources,options.community.enabled))
    }
    // Retain results from unchanged services. Removing a key cancels its own HTTP call.
    val replies = mutableListOf<List<VideoMark>?>()
    if (clip != null && clip.bvid.startsWith("BV")) {
        for (group in groups) key(clip.bvid,clip.cid,group,reload) {
            val result by produceState<List<VideoMark>?>(null) {
                value = CommunityLookup.load(group) { CommunityLookup.query(clip,it) }
            }
            replies.add(result)
        }
    }
    val community = remember(replies) { mergeCommunityMarks(replies.filterNotNull()) }
    val pending = replies.any { it == null }
    val season = detail?.episodeMarks?.get(clip?.episode).orEmpty()
    // Preserve playurl-only timings through quality and DASH-to-progressive retries.
    var previous by remember(id) { mutableStateOf(emptyList<VideoMark>()) }
    val official = stream?.marks.orEmpty().ifEmpty { previous }
    SideEffect { previous = official }
    return remember(chapters,season,official,community,options,duration,pending) {
        VideoTimeline(chapters + (official + season).distinctBy { it.kind } + community,
            options,duration,waitingForCommunity = pending)
    }
}

internal class PlayerMarks(private val player: Playback, private val control: SkipControl) {
    var receipt by mutableStateOf<SkipReceipt?>(null)
        private set
    var prompt by mutableStateOf<SkipPrompt?>(null)
        private set

    fun update(timeline: VideoTimeline) {
        val position = player.position
        val available = player.ready && !player.ended && player.error == null && !player.locked && player.previewMs == null
        player.nextSkipMs = if (available) timeline.active.firstOrNull {
            it.start > position && timeline.options.policy(it).auto
        }?.start else null
        prompt = if (available) control.prompt(timeline,position) else null
        if (available) control.due(timeline,position,player.playing)?.let { jump(it,automatic = true) }
    }

    fun userSeek(timeline: VideoTimeline, target: Long) {
        receipt = null
        prompt = null
        control.userSeek(timeline,target)
    }

    fun cancel() {
        prompt?.let { control.cancel(it.mark) }
        prompt = null
    }

    fun jump(mark: VideoMark, automatic: Boolean = false) {
        if (!player.ready || player.locked || player.previewMs != null || mark.kind == MarkKind.FULL) return
        if (!automatic && player.playing) player.tick()
        if (!mark.skippable || player.position >= mark.end) {
            player.seek(if (mark.skippable) mark.end else mark.start)
            if (mark.skippable) control.cancel(mark)
            return
        }
        val skipped = control.skip(mark,player.position)
        prompt = null
        if (automatic) {
            receipt = skipped
            player.seek(mark.end,user = false)
        } else {
            player.seek(mark.end)
            // userSeek clears blocks at the destination. Keep this interval
            // suppressed if the user immediately undoes the manual skip.
            control.cancel(mark)
        }
    }

    fun undo() {
        if (player.locked) return
        val last = receipt ?: return
        prompt = null
        player.seek(control.undo(last),user = false)
        receipt = null
    }

    fun expire() { receipt = null }
}

@Composable
internal fun rememberPlayerMarks(player: Playback?, timeline: VideoTimeline, locked: Boolean, key: String): PlayerMarks? {
    val control = remember(key) { SkipControl() }
    if (player == null || player.live) return null
    val state = remember(player,control) { PlayerMarks(player,control) }
    DisposableEffect(state,timeline) {
        player.onUserSeek = { state.userSeek(timeline,it) }
        onDispose { player.onUserSeek = null; player.nextSkipMs = null }
    }
    LaunchedEffect(state,timeline,locked) {
        snapshotFlow {
            listOf(player.position,player.playing,player.ended,player.ready,player.error,player.previewMs,player.seekRevision)
        }.collect { state.update(timeline) }
    }
    val change = player.seekFeedback.change
    LaunchedEffect(player,change) {
        if (change != null) { delay(player.seekFeedback.remainingMs(change)); player.seekFeedback.dismiss(change) }
    }
    LaunchedEffect(state,state.receipt) {
        if (state.receipt != null) { delay(SEEK_NOTICE_MS); state.expire() }
    }
    return state
}
