package ink.tooru.bicobico.content

import androidx.compose.runtime.*
import ink.tooru.bicobico.assistant.*
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.domain.model.SearchKind
import ink.tooru.bicobico.player.Playback
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class RequestedPlayback(val key: String, val revision: Int, val options: Selection) {
    val result = CompletableDeferred<CommandResult>()
}

@Composable
internal fun BindAssistantSelection(navigation: HomeNavigation, account: Account,
                                   visit: (Long) -> Unit, open: (Clip,RequestedPlayback) -> Unit) {
    val show by rememberUpdatedState(visit)
    val play by rememberUpdatedState(open)
    val allowed = CinemaSettings.assistant
    DisposableEffect(account,account.revision,allowed,navigation) {
        if (!allowed) return@DisposableEffect onDispose {}
        val revision = account.revision
        suspend fun select(request: Selection, current: () -> Boolean): CommandResult {
            val choice = navigation.selectionRevision
            val previous = navigation.playingClip?.key
            fun permitted() = current() && CinemaSettings.assistant && revision == account.revision &&
                choice == navigation.selectionRevision && previous == navigation.playingClip?.key &&
                AssistantBridge.selectionBlocked?.invoke() != true
            if (!permitted()) return rejected("请先退出全景模式或解除播放锁定")
            val term = request.keyword
            val user = when (request.source) {
                "creator","profile" -> account.findCreator(term,navigation.playingClip)
                    ?: return rejected("未找到唯一匹配的 UP 主，请使用完整昵称或 UID")
                else -> null
            }
            if (!permitted()) return rejected("窗口或账号已变化，请重试")
            val clip = when (request.source) {
                "profile" -> {
                    show(requireNotNull(user))
                    return ok("已请求打开 UP 主空间")
                }
                "results" -> AssistantBridge.results?.invoke()?.getOrNull(request.number-1)?.clip
                    ?: return rejected("当前搜索页没有这个序号的视频，请等待加载或检查序号")
                "search" -> RemoteSearchRepository(account).lookup(term,SearchKind.VIDEO,1,"").entries
                    .visibleTo(account.hidden).getOrNull(request.number-1)?.clip
                    ?: return rejected("没有找到对应序号的视频")
                "bvid" -> Bili.details(Clip("","","",term)).clip
                "creator" -> account.latestUpload(user)
                "following" -> {
                    if (account.user == null) return rejected("请先登录哔哩哔哩，再播放关注动态")
                    account.latestUpload(null)
                }
                else -> null
            } ?: return rejected("近期没有找到可播放的投稿")
            currentCoroutineContext().ensureActive()
            if (!permitted() || clip.key in account.hidden || "mid:${clip.mid}" in account.hidden)
                return rejected("当前视频不可用或窗口已变化，请重试")
            val pending = RequestedPlayback(clip.key,revision,request)
            try {
                play(clip,pending)
                return pending.result.await()
            } finally {
                pending.result.cancel()
                if (navigation.requestedPlayback === pending) navigation.requestedPlayback = null
            }
        }
        lateinit var handler: suspend (Selection) -> CommandResult
        handler = { select(it) { AssistantBridge.selection === handler } }
        AssistantBridge.selection = handler
        onDispose { if (AssistantBridge.selection === handler) AssistantBridge.selection = null }
    }
}

// Complete only on the requested player. A timeout, replacement, or sign-out discards all options.
@Composable
internal fun CompleteAssistantPlayback(navigation: HomeNavigation, key: String, revision: Int,
                                       p: Playback?, active: Boolean, failure: String?,
                                       panels: PlayerPanels, opts: PlaybackOptions, focus: () -> Boolean) {
    val pending = navigation.requestedPlayback ?: return
    val allowed = CinemaSettings.assistant
    LaunchedEffect(pending,key,revision,p,active,p?.playing,failure,allowed) {
        if (!pending.result.isActive) return@LaunchedEffect
        if (pending.key != key || pending.revision != revision || !allowed || panels.locked ||
            p?.locked == true || p?.immersive == true || failure != null) {
            pending.result.complete(rejected("播放失败或窗口已变化，请查看 CinePerch"))
            return@LaunchedEffect
        }
        if (p == null || !active) return@LaunchedEffect
        if (!p.playing) {
            p.requestPlaying(true)
            return@LaunchedEffect
        }
        val request = pending.options
        if (request.danmaku != "keep") opts.dan.value = request.danmaku == "on"
        val changeFocus = request.focus != "keep" && panels.focused != (request.focus == "on")
        val result = when {
            !changeFocus -> ok("视频已开始播放")
            focus() -> ok("视频已开始播放，已请求切换聚焦状态")
            else -> rejected("视频已开始播放，聚焦状态未能切换")
        }
        pending.result.complete(result)
    }
}
