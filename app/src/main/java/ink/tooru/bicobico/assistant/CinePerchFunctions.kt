package ink.tooru.bicobico.assistant

import androidx.appfunctions.AppFunctionContext
import androidx.appfunctions.AppFunctionSchemaDefinition
import androidx.appfunctions.AppFunctionSerializable
import androidx.appfunctions.service.AppFunction

@AppFunctionSerializable
data class CommandResult(val success: Boolean, val code: Int, val message: String, val extra: String)

internal sealed interface Command {
    data object Pause : Command
    data object Resume : Command
    data class Seek(val seconds: Int,val relative: Boolean) : Command
    data class Speed(val speed: Double) : Command
    data class Dan(val visible: Boolean) : Command
    data class Resize(val operation: String) : Command
    data class Percent(val percent: Int) : Command
    data class Focus(val enabled: Boolean) : Command
    data class Layout(val layout: String) : Command
    data class Switch(val next: Boolean) : Command
    data class Search(val keyword: String) : Command
}

@AppFunctionSchemaDefinition(name = "cineperch.pause",version = 1,category = "cineperch")
interface PauseVideoSchema {
    suspend fun pauseVideo(appFunctionContext: AppFunctionContext): CommandResult
}

@AppFunctionSchemaDefinition(name = "cineperch.play",version = 1,category = "cineperch")
interface ResumeVideoSchema {
    suspend fun resumeVideo(appFunctionContext: AppFunctionContext): CommandResult
}

@AppFunctionSchemaDefinition(name = "cineperch.seek",version = 1,category = "cineperch")
interface SeekVideoSchema {
    suspend fun seekVideo(appFunctionContext: AppFunctionContext, seconds: Int, relative: Boolean): CommandResult
}

@AppFunctionSchemaDefinition(name = "cineperch.set_playback_speed",version = 1,category = "cineperch")
interface SetPlaybackSpeedSchema {
    suspend fun setPlaybackSpeed(appFunctionContext: AppFunctionContext, speed: Double): CommandResult
}

@AppFunctionSchemaDefinition(name = "cineperch.danmaku",version = 1,category = "cineperch")
interface ShowDanmakuSchema {
    suspend fun showDanmaku(appFunctionContext: AppFunctionContext, visible: Boolean): CommandResult
}

@AppFunctionSchemaDefinition(name = "cineperch.resize_screen",version = 1,category = "cineperch")
interface ResizeScreenSchema {
    suspend fun resizeScreen(appFunctionContext: AppFunctionContext, operation: String): CommandResult
}

@AppFunctionSchemaDefinition(name = "cineperch.focus",version = 1,category = "cineperch")
interface FocusVideoSchema {
    suspend fun focusVideo(appFunctionContext: AppFunctionContext, enabled: Boolean): CommandResult
}

@AppFunctionSchemaDefinition(name = "cineperch.layout",version = 1,category = "cineperch")
interface ChangeScreenSchema {
    suspend fun changeScreen(appFunctionContext: AppFunctionContext, layout: String): CommandResult
}

@AppFunctionSchemaDefinition(name = "cineperch.switch_video",version = 1,category = "cineperch")
interface SwitchVideoSchema {
    suspend fun switchVideo(appFunctionContext: AppFunctionContext, next: Boolean): CommandResult
}

@AppFunctionSchemaDefinition(name = "cineperch.search_video",version = 1,category = "cineperch")
interface SearchVideoSchema {
    suspend fun searchVideo(appFunctionContext: AppFunctionContext, keyword: String): CommandResult
}

@AppFunctionSchemaDefinition(name = "cineperch.resize_percent",version = 1,category = "cineperch")
interface ResizeByPercentSchema {
    suspend fun resizeByPercent(appFunctionContext: AppFunctionContext, percent: Int): CommandResult
}

@AppFunctionSchemaDefinition(name = "cineperch.open_creator",version = 1,category = "cineperch")
interface OpenCreatorSchema {
    suspend fun openCreator(appFunctionContext: AppFunctionContext, creator: String): CommandResult
}

@AppFunctionSchemaDefinition(name = "cineperch.watch_video",version = 1,category = "cineperch")
interface WatchVideoSchema {
    suspend fun watchVideo(appFunctionContext: AppFunctionContext, source: String, keyword: String,
                           number: Int, danmaku: String, focus: String): CommandResult
}

class CinePerchFunctions : PauseVideoSchema,
    ResumeVideoSchema,
    SeekVideoSchema,
    SetPlaybackSpeedSchema,
    ShowDanmakuSchema,
    ResizeScreenSchema,
    FocusVideoSchema,
    ChangeScreenSchema,
    SwitchVideoSchema,
    SearchVideoSchema,
    ResizeByPercentSchema,
    OpenCreatorSchema,
    WatchVideoSchema {
    /**
     * 暂停 CinePerch 中正在播放的内容，已暂停时保持暂停。
     * @return 执行状态与提示。失败时请告知用户具体原因。
     */
    @AppFunction(isDescribedByKDoc = true)
    override suspend fun pauseVideo(appFunctionContext: AppFunctionContext): CommandResult =
        AssistantBridge.execute(Command.Pause)

    /**
     * 继续播放 CinePerch 已打开的点播或直播，已在播放时保持播放。
     * @return 执行状态与提示。失败时请告知用户具体原因。
     */
    @AppFunction(isDescribedByKDoc = true)
    override suspend fun resumeVideo(appFunctionContext: AppFunctionContext): CommandResult =
        AssistantBridge.execute(Command.Resume)

    /**
     * 在 CinePerch 的当前点播里定位或快进、快退。直播不支持跳转。
     * @param seconds 目标秒数或偏移秒数。相对快退使用负数。
     * @param relative 为 true 时从当前位置加上 seconds，为 false 时跳到从开头算起的秒数。
     * @return 执行状态与提示。失败时请告知用户具体原因。
     */
    @AppFunction(isDescribedByKDoc = true)
    override suspend fun seekVideo(appFunctionContext: AppFunctionContext, seconds: Int, relative: Boolean): CommandResult =
        AssistantBridge.execute(Command.Seek(seconds,relative))

    /**
     * 调节 CinePerch 当前点播的播放倍速。
     * @param speed 播放倍数，仅可传 0.5、0.75、1、1.25、1.5、1.75、2、3，正常速度为 1。
     * @return 执行状态与提示。失败时请告知用户具体原因。
     */
    @AppFunction(isDescribedByKDoc = true)
    override suspend fun setPlaybackSpeed(appFunctionContext: AppFunctionContext, speed: Double): CommandResult =
        AssistantBridge.execute(Command.Speed(speed))

    /**
     * 控制 CinePerch 画面上的弹幕显示。
     * @param visible 为 true 时显示弹幕，为 false 时隐藏弹幕。
     * @return 执行状态与提示。失败时请告知用户具体原因。
     */
    @AppFunction(isDescribedByKDoc = true)
    override suspend fun showDanmaku(appFunctionContext: AppFunctionContext, visible: Boolean): CommandResult =
        AssistantBridge.execute(Command.Dan(visible))

    /**
     * 调整当前 CinePerch 视频播放窗口的大小，保留视频比例。
     * @param operation 只可传 increase 放大一档、decrease 缩小一档、default 恢复高度、max 最大或 min 最小。
     * @return 执行状态与提示。失败时请告知用户具体原因。
     */
    @AppFunction(isDescribedByKDoc = true)
    override suspend fun resizeScreen(appFunctionContext: AppFunctionContext, operation: String): CommandResult =
        AssistantBridge.execute(Command.Resize(operation))

    /**
     * 进入或退出 CinePerch 聚焦模式。进入时按用户设定选择播放器。
     * @param enabled 为 true 时进入聚焦，为 false 时恢复两侧面板。
     * @return 执行状态与提示。失败时请告知用户具体原因。
     */
    @AppFunction(isDescribedByKDoc = true)
    override suspend fun focusVideo(appFunctionContext: AppFunctionContext, enabled: Boolean): CommandResult =
        AssistantBridge.execute(Command.Focus(enabled))

    /**
     * 为 CinePerch 选择大屏布局，将作为以后播放的偏好。
     * @param layout 只可传 flat 平面、curve 自适应曲面或 wings 三屏环抱。
     * @return 执行状态与提示。失败时请告知用户具体原因。
     */
    @AppFunction(isDescribedByKDoc = true)
    override suspend fun changeScreen(appFunctionContext: AppFunctionContext, layout: String): CommandResult =
        AssistantBridge.execute(Command.Layout(layout))

    /**
     * 在当前 CinePerch 播放队列或选集中切换上一条和下一条。
     * @param next 为 true 时下一条，为 false 时上一条。
     * @return 执行状态与提示。失败时请告知用户具体原因。
     */
    @AppFunction(isDescribedByKDoc = true)
    override suspend fun switchVideo(appFunctionContext: AppFunctionContext, next: Boolean): CommandResult =
        AssistantBridge.execute(Command.Switch(next))

    /**
     * 打开 CinePerch 中的哔哩哔哩搜索结果，供用户自行选片。
     * @param keyword 用户要求搜索的词语，限 1 至 80 个字符。
     * @return 执行状态与提示。失败时请告知用户具体原因。
     */
    @AppFunction(isDescribedByKDoc = true)
    override suspend fun searchVideo(appFunctionContext: AppFunctionContext, keyword: String): CommandResult =
        AssistantBridge.execute(Command.Search(keyword))

    /**
     * 按相对百分比缩放 CinePerch 视频窗口，保持画面比例，超出范围时停在边界。
     * @param percent 放大传正数 1 到 200，缩小传负数 -99 到 -1。放大百分之二十传 20。
     * @return 操作结果。
     */
    @AppFunction(isDescribedByKDoc = true)
    override suspend fun resizeByPercent(appFunctionContext: AppFunctionContext, percent: Int): CommandResult =
        AssistantBridge.execute(Command.Percent(percent))

    /**
     * 在 CinePerch 中打开指定哔哩哔哩 UP 主的个人空间。
     * @param creator UP 主完整昵称，或以 UID 开头的用户编号。
     * @return 操作结果。找不到对应用户时请核对昵称。
     */
    @AppFunction(isDescribedByKDoc = true)
    override suspend fun openCreator(appFunctionContext: AppFunctionContext, creator: String): CommandResult =
        AssistantBridge.select(Selection("profile",creator.trim()))

    /**
     * 在 CinePerch 播放指定视频，可在同一次调用中设置弹幕和聚焦。支持播放某位 UP 主或关注动态的最新投稿。
     * @param source results 当前搜索结果、search 按关键词搜索并播放、creator 指定 UP 主最新投稿、following 关注动态最新投稿、bvid 指定 BV 号。
     * @param keyword search 传搜索词，creator 传完整昵称或 UID 加编号，bvid 传 BV 号，其余传空字符串。
     * @param number 从 1 开始的搜索结果序号，默认传 1。非搜索来源只传 1。
     * @param danmaku 开弹幕传 on，关弹幕传 off，未指定传 keep。
     * @param focus 进入聚焦传 on，退出聚焦传 off，未指定传 keep。
     * @return 播放结果和提示信息。
     */
    @AppFunction(isDescribedByKDoc = true)
    override suspend fun watchVideo(appFunctionContext: AppFunctionContext, source: String, keyword: String,
                                    number: Int, danmaku: String, focus: String): CommandResult {
        if (source == "profile") return rejected("请使用打开空间功能")
        return AssistantBridge.select(Selection(source,keyword.trim(),number,danmaku,focus))
    }
}
