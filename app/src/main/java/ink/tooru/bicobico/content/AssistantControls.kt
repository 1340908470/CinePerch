package ink.tooru.bicobico.content

import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import ink.tooru.bicobico.assistant.*
import ink.tooru.bicobico.player.Playback
import ink.tooru.bicobico.player.PlayerSize
import ink.tooru.bicobico.player.ScreenLayout

@Composable
internal fun BindAssistantHome(navigation: HomeNavigation) {
    val context = androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(navigation,context) {
        val search: (String) -> Unit = {
            navigation.userSelectedVideo()
            navigation.homeMaskDismissed = true
            navigation.searchTag(context,it)
        }
        AssistantBridge.home = search
        onDispose { if (AssistantBridge.home === search) AssistantBridge.home = null }
    }
}

@Composable
internal fun BindAssistantPlayer(p: Playback?, panels: PlayerPanels, opts: PlaybackOptions,
                                framing: VideoFraming, layout: PlayerSize, focus: () -> Boolean,
                                navigation: PlayerNavigation?) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val handle by rememberUpdatedState<(Command) -> CommandResult>(action@{ command ->
        if (p == null || !p.ready || p.error != null || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
            return@action rejected("请先打开可播放的视频并等待加载完成")
        if (panels.locked || p.locked) return@action rejected("请先解除播放控制锁定")
        if (p.immersive) return@action rejected("请先退出全景模式")
        when (command) {
            Command.Pause, Command.Resume -> {
                val play = command == Command.Resume
                p.requestPlaying(play)
                ok(if (play) "已请求继续播放" else "已请求暂停")
            }
            is Command.Seek -> {
                if (p.live) return@action rejected("直播无法跳转")
                val ms = requestedSeek(command.seconds,command.relative,p.position,p.duration)
                    ?: return@action rejected("请提供有效的播放位置")
                p.seek(ms)
                ok("已跳转到第 ${ms / 1000} 秒")
            }
            is Command.Speed -> {
                if (p.live) return@action rejected("直播无法调速")
                val speed = requestedSpeed(command.speed) ?: return@action rejected("不支持这个倍速")
                p.changeSpeed(speed)
                if (p.speed != speed) return@action rejected("当前播放器无法切换到这个倍速")
                opts.normalSpeed = speed
                ok("已调整为 ${speed} 倍速")
            }
            is Command.Dan -> {
                opts.dan.value = command.visible
                ok(if (command.visible) "已开启弹幕" else "已关闭弹幕")
            }
            is Command.Resize -> {
                val h = requestedHeight(command.operation,panels.currentHeight,panels.homeSize.height,layout.aspect)
                    ?: return@action rejected("请选择放大、缩小、还原、最大或最小")
                framing.scale(panels,h)
                ok("已请求调整播放窗口大小")
            }
            is Command.Percent -> {
                val height = percentHeight(command.percent,layout.height,layout.aspect)
                    ?: return@action rejected("请说出放大或缩小的百分比")
                if (height == layout.height) return@action ok("窗口已达到大小限制")
                framing.scale(panels,height)
                ok("已请求调整播放窗口大小")
            }
            is Command.Focus -> when {
                panels.focused == command.enabled -> ok("已经是所选模式")
                focus() -> ok(if (command.enabled) "已请求进入聚焦模式" else "已退出聚焦模式")
                else -> rejected("正在切换播放器，请稍后再试")
            }
            is Command.Layout -> {
                val choice = requestedLayout(command.layout) ?: return@action rejected("请指定平面、曲面或三屏环抱")
                if (choice == ScreenLayout.CYLINDER && (p.stereo || p.format.render || p.curveUnavailable))
                    return@action rejected("请切换到普通平面视频后再使用曲面")
                CinemaSettings.selectScreen(choice)
                ok("已选择${choice.label}")
            }
            is Command.Switch -> {
                val switch = if (command.next) navigation?.next else navigation?.previous
                if (switch == null) return@action rejected("当前列表没有对应的视频")
                switch()
                ok("已请求切换视频")
            }
            is Command.Search -> rejected("请在首页搜索")
        }
    })
    DisposableEffect(p,lifecycle) {
        val callback: (Command) -> CommandResult = { handle(it) }
        val blocked = { panels.locked || p?.locked == true || p?.immersive == true }
        AssistantBridge.player = callback
        AssistantBridge.selectionBlocked = blocked
        onDispose {
            if (AssistantBridge.player === callback) AssistantBridge.player = null
            if (AssistantBridge.selectionBlocked === blocked) AssistantBridge.selectionBlocked = null
        }
    }
}
