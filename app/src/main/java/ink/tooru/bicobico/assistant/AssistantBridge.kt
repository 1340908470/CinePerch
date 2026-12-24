package ink.tooru.bicobico.assistant

import android.util.Log
import ink.tooru.bicobico.content.CinemaSettings
import ink.tooru.bicobico.data.FeedLimited
import ink.tooru.bicobico.data.ServiceError
import ink.tooru.bicobico.data.SignedOut
import ink.tooru.bicobico.domain.model.SearchHit
import ink.tooru.bicobico.player.PlayerSize
import ink.tooru.bicobico.player.ScreenLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

internal fun ok(message: String) = CommandResult(true,0,message,"{}")
internal fun rejected(message: String) = CommandResult(false,1,message,"{}")

internal fun requestedHeight(operation: String, current: Int, home: Int, aspect: Float): Int? {
    val step = (home * .1f).roundToInt()
    return when (operation) {
        "increase" -> current + step
        "decrease" -> current - step
        "default" -> home
        "max" -> PlayerSize.maxHeight(aspect)
        "min" -> PlayerSize.MIN
        else -> return null
    }.coerceIn(PlayerSize.MIN,PlayerSize.maxHeight(aspect))
}

internal fun percentHeight(percent: Int, current: Int, aspect: Float): Int? {
    if (percent !in -99..200 || percent == 0) return null
    return (current * (100 + percent) / 100f).roundToInt().coerceIn(PlayerSize.MIN,PlayerSize.maxHeight(aspect))
}

internal fun requestedSeek(seconds: Int, relative: Boolean, position: Long, duration: Long): Long? {
    if (duration <= 0L || (!relative && seconds < 0)) return null
    val base = if (relative) position else 0L
    return (base + seconds * 1000L).coerceIn(0L,duration)
}

internal fun requestedSpeed(speed: Double): Float? =
    speed.takeIf { it in listOf(.5,.75,1.0,1.25,1.5,1.75,2.0,3.0) }?.toFloat()

internal fun requestedLayout(mode: String): ScreenLayout? = when (mode) {
    "flat" -> ScreenLayout.FLAT
    "curve" -> ScreenLayout.CYLINDER
    "wings" -> ScreenLayout.WINGS
    else -> null
}

// Android binds the permission-protected service. Only live Compose owners can act.
// No intents, account data, URLs, or commands are queued for a later session.
internal object AssistantBridge {
    var home: ((String) -> Unit)? = null
    var player: ((Command) -> CommandResult)? = null
    var selection: (suspend (Selection) -> CommandResult)? = null
    var selectionBlocked: (() -> Boolean)? = null
    var results: (() -> List<SearchHit>)? = null
    private var selecting = false

    suspend fun select(request: Selection): CommandResult = withContext(Dispatchers.Main.immediate) {
        if (!CinemaSettings.assistant) return@withContext disabled()
        if (selecting) return@withContext rejected("正在选片，请稍后再试")
        if (!request.valid()) return@withContext rejected("请检查视频来源、序号和播放选项")
        val run = selection ?: return@withContext rejected("请先打开 CinePerch 首页")
        selecting = true
        try {
            withTimeoutOrNull(15000L) { run(request) } ?: rejected("尚未确认结果，请查看 CinePerch 当前窗口")
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignedOut) {
            rejected("请先在 CinePerch 登录哔哩哔哩")
        } catch (e: FeedLimited) {
            rejected("动态暂时受限，请稍后再试")
        } catch (e: ServiceError) {
            Log.w("CinePerch","Selection service status=${e.status}")
            rejected(when {
                request.source == "profile" || request.source == "creator" -> "暂时查不到该 UP 主或投稿，请检查昵称、改用 UID 或稍后重试"
                else -> "暂时无法取得搜索结果，请稍后重试或提供视频 BV 号"
            })
        } catch (e: Exception) {
            Log.w("CinePerch","Selection unavailable: ${e.javaClass.simpleName}")
            rejected("暂时无法获取内容，请在 CinePerch 中检查登录或网络状态")
        } finally {
            selecting = false
        }
    }

    private fun disabled() = rejected("请先在 CinePerch 的「我的 → 设置」开启豆包语音控制")

    suspend fun execute(command: Command): CommandResult = withContext(Dispatchers.Main.immediate) {
        route(command,CinemaSettings.assistant)
    }

    fun route(command: Command, enabled: Boolean): CommandResult {
        if (!enabled) return disabled()
        return try {
            when (command) {
                is Command.Search -> {
                    val term = command.keyword.trim()
                    if (term.length !in 1..80 || term.any { it.isISOControl() }) return rejected("请提供简短的搜索词")
                    val search = home ?: return rejected("请先打开 CinePerch 首页")
                    if (selectionBlocked?.invoke() == true) return rejected("请先解除播放锁定或退出全景")
                    results = null
                    search(term)
                    ok("已提交搜索，请在 CinePerch 选择视频")
                }
                else -> player?.invoke(command) ?: rejected("请先在 CinePerch 打开视频")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("CinePerch","Assistant unavailable: ${e.javaClass.simpleName}")
            rejected("当前窗口无法执行，请返回 CinePerch 重试")
        }
    }
}
