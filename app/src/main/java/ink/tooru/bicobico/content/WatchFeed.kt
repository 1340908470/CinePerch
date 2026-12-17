package ink.tooru.bicobico.content

import android.content.SharedPreferences
import androidx.compose.runtime.*
import ink.tooru.bicobico.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

internal class WatchFeed(
    val channel: Channel, val revision: Int, private var index: Int,
    cards: List<Clip>, private val prefs: SharedPreferences
) {
    private val saved = WatchFilter(
        prefs.getInt("feedMin",-1).takeIf { it >= 0 },
        prefs.getInt("feedMax",-1).takeIf { it > 0 }
    )
    var queue by mutableStateOf(WatchQueue(saved).append(cards).start())
        private set
    var editing by mutableStateOf(false)
    var automatic by mutableStateOf(prefs.getBoolean("feedAuto",true))
        private set
    // -1 disables history, 0 follows normal playback, positive values delay recording.
    var historySeconds by mutableIntStateOf(prefs.getInt("feedHistorySeconds",5))
        private set

    fun changeHistory(seconds: Int) {
        historySeconds = seconds
        prefs.edit().putInt("feedHistorySeconds",seconds).apply()
    }
    var loading by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var ticket by mutableIntStateOf(0)
        private set

    fun autoplay(value: Boolean) {
        automatic = value
        prefs.edit().putBoolean("feedAuto",value).apply()
    }

    fun applyFilter(filter: WatchFilter) {
        require(filter.valid)
        prefs.edit().putInt("feedMin",filter.minMinutes ?: -1).putInt("feedMax",filter.maxMinutes ?: -1).apply()
        queue = queue.copy(filter = filter).start()
        editing = false
        request()
    }

    fun request() {
        if (!loading) {
            notice = null
            ticket++
        }
    }

    fun advance(target: Clip? = queue.upcoming.firstOrNull()) {
        queue = queue.next(target)
        if (notice == null && queue.upcoming.size <= 3) request()
    }

    fun back() { queue = queue.previous() }

    fun hide(hidden: Set<String>, feedback: Set<String>) {
        queue = queue.visible(hidden,feedback)
    }

    // Only explicit actions or a consumed card can start another bounded refill.
    suspend fun refill(account: Account) {
        if (queue.upcoming.size > 3 || notice != null) return
        loading = true
        try {
            repeat(2) {
                delay(900)
                if (account.revision != revision || queue.upcoming.size > 3) return
                val page = if (channel == Channel.HOME) account.recommendations(index,true)
                    else Bili.catalog(Channel.HOT,index)
                coroutineContext.ensureActive()
                if (account.revision != revision) return
                index++
                val updated = queue.append(page).visible(account.hidden,account.feedback)
                val noNew = updated.seen.size == queue.seen.size
                queue = updated.start()
                if (noNew) {
                    notice = "暂时没有新视频"
                    return
                }
            }
            if (queue.upcoming.isEmpty()) notice = "这两批没有更多符合条件的视频"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            notice = e.readable()
        } finally {
            loading = false
        }
    }
}

@Composable
internal fun FeedUpdates(feed: WatchFeed, account: Account) {
    LaunchedEffect(feed,account.hidden,account.feedback) { feed.hide(account.hidden,account.feedback) }
    LaunchedEffect(feed,feed.ticket) { feed.refill(account) }
}
