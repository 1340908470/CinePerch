package ink.tooru.bicobico.data

import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import javax.net.ssl.SSLException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Only predefined events cross the logging boundary. No messages, identifiers or request data.
internal enum class AppEvent(val description: String) {
    START("应用启动"), HOME_READY("首页列表加载成功"),
    FEED_READY("动态加载成功"), FEED_APPEND("动态翻页成功"), FEED_END("动态已到末页"),
    PLAYER_NATIVE("准备原生播放"), PLAYER_COMPAT("准备兼容播放"), PLAYER_3D("准备实时 3D 播放"),
    PLAYER_READY("播放器就绪"), SOURCE_ERROR("媒体源读取失败"), PLAYER_ERROR("播放失败"),
    TIMEOUT("网络超时"), DNS_ERROR("域名解析失败"), TLS_ERROR("安全连接失败"),
    IO_ERROR("读写或连接失败"), RATE_LIMIT("请求受限"), AUTH_REQUIRED("需要登录"),
    SERVICE_ERROR("服务返回错误"), LOAD_ERROR("内容加载失败");

    companion object {
        fun failure(error: Throwable) = when (error) {
            is SocketTimeoutException -> TIMEOUT
            is UnknownHostException -> DNS_ERROR
            is SSLException -> TLS_ERROR
            is IOException -> IO_ERROR
            is FeedLimited -> RATE_LIMIT
            is SignedOut -> AUTH_REQUIRED
            is ServiceError -> SERVICE_ERROR
            else -> LOAD_ERROR
        }
    }
}

internal class EventJournal(directory: File, private val maxBytes: Long = 16 * 1024) {
    private val current = File(directory, "events.log")
    private val previous = File(directory, "events.old")

    fun append(event: AppEvent) {
        if (current.length() >= maxBytes) {
            Files.move(current.toPath(), previous.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        current.appendText("${Instant.now().epochSecond} ${event.name}\n")
    }

    // Decode and reconstruct every line, including files left by an older app version.
    fun recent(): List<String> = listOf(previous, current).filter { it.isFile }.flatMap { file ->
        file.useLines { lines ->
            lines.mapNotNull { line ->
                val seconds = line.substringBefore(' ').toLongOrNull() ?: return@mapNotNull null
                if (seconds !in 0L..253402300799L) return@mapNotNull null
                val name = line.substringAfter(' ')
                val event = AppEvent.entries.find { it.name == name } ?: return@mapNotNull null
                "${Instant.ofEpochSecond(seconds)}  ${event.name}  ${event.description}"
            }.toList()
        }
    }.takeLast(300)
}

internal object Diagnostics {
    private val io = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(io)
    private var journal: EventJournal? = null

    fun start(directory: File) {
        journal = EventJournal(directory)
        record(AppEvent.START)
    }

    fun record(event: AppEvent) {
        val log = journal ?: return
        scope.launch {
            // An unavailable or full filesystem must not interrupt playback.
            try { log.append(event) } catch (_: IOException) { }
        }
    }

    suspend fun recent() = withContext(io) { requireNotNull(journal).recent() }
}
