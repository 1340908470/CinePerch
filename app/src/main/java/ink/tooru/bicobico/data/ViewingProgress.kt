package ink.tooru.bicobico.data

import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.io.IOException
import kotlinx.coroutines.channels.Channel
import org.json.JSONObject

internal data class Bookmark(val cid: Long, val ms: Long, val episode: Long = 0)
internal val Clip.progressGroup get() = if (season > 0) "season:$season" else "video:$bvid"

internal fun playerBookmark(data: JSONObject): Bookmark? {
    val cid = data.optLong("last_play_cid",data.optLong("lastplaycid"))
    val time = data.optLong("last_play_time",data.optLong("lastplaytime",Long.MIN_VALUE))
    return if (cid > 0 && time >= -1) Bookmark(cid,time) else null
}

internal fun seasonBookmark(data: JSONObject): Bookmark? {
    val progress = data.optJSONObject("progress") ?: return null
    val ep = progress.optLong("last_ep_id")
    val time = progress.optLong("last_time",Long.MIN_VALUE)
    return if (ep > 0 && time in -1..Int.MAX_VALUE.toLong()) Bookmark(0,time*1000,ep) else null
}

internal fun resumePoint(source: Clip, detail: Detail, bookmark: Bookmark?, localCid: Long,
                         localTime: (Clip) -> Long): Pair<Detail,Long> {
    if (source.live) return detail to 0L
    fun Clip.matches(b: Bookmark) = if (b.episode > 0) episode == b.episode else cid > 0 && cid == b.cid
    val choice = bookmark ?: Bookmark(localCid,0)
    val clip = if (source.explicitPart || source.episode > 0 || detail.parts.size < 2) detail.clip
        else detail.parts.firstOrNull { it.matches(choice) } ?: detail.clip
    val time = bookmark?.takeIf { clip.matches(it) }?.ms ?: localTime(clip)
    val length = clip.duration*1000
    val resume = if (time <= 0 || length > 0 && time >= length-minOf(3000,length/20)) 0L else time
    return detail.copy(clip = clip) to resume
}

internal fun heartbeat(clip: Clip, seconds: Long): Map<String,String> {
    require(!clip.live && clip.cid > 0 && (clip.bvid.isNotEmpty() || clip.aid > 0) && seconds >= -1)
    return buildMap {
        if (clip.bvid.isNotEmpty()) put("bvid",clip.bvid) else put("aid",clip.aid.toString())
        put("cid",clip.cid.toString())
        put("played_time",seconds.toString())
        put("type",if (clip.episode > 0) "4" else "3")
        if (clip.episode > 0) {
            put("epid",clip.episode.toString())
            if (clip.season > 0) put("sid",clip.season.toString())
            if (clip.seasonType > 0) put("sub_type",clip.seasonType.toString())
        }
    }
}

internal suspend fun Account.playerData(clip: Clip): JSONObject {
    val fields = buildMap {
        put("cid",clip.cid.toString())
        if (clip.aid > 0) put("aid",clip.aid.toString())
        if (clip.bvid.isNotBlank()) put("bvid",clip.bvid)
        if (clip.episode > 0) put("ep_id",clip.episode.toString())
        if (clip.season > 0) put("season_id",clip.season.toString())
    }
    val url = webQuery(fields)?.let { "/x/player/wbi/v2?$it" }
        ?: "/x/player/v2?" + fields.entries.joinToString("&") { "${it.key}=${it.value}" }
    return read(url)
}

internal fun historyRetryDelay(failure: Exception, attempts: Int): Long? {
    if (failure !is IOException) return null
    return when (attempts) {
        0 -> 3000L
        1 -> 12000L
        else -> null
    }
}

// Confined to Main. A window may close while the final request is in flight.
internal class ProgressSync(private val account: Account) {
    private class Report(val revision: Int,val clip: Clip,val seconds: Long) {
        val created = android.os.SystemClock.elapsedRealtime()
        var retries = 0
        var error: String? = null
    }
    private val queue = Channel<Report>(32,kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
    private val pending = linkedMapOf<String,Report>()
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    init {
        scope.launch {
            for (report in queue) {
                val key = report.clip.historyIdentity
                if (pending[key] !== report || !enabled(report.revision)) continue
                try {
                    account.submit("/x/click-interface/web/heartbeat",heartbeat(report.clip,report.seconds))
                    if (pending[key] === report) pending.remove(key)
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    if (!enabled(report.revision) || pending[key] !== report) continue
                    val wait = historyRetryDelay(e,report.retries)
                    report.error = when {
                        wait != null -> "已存本机，稍后自动重试同步"
                        e is ServiceError -> e.message ?: "进度同步失败，已保存在本机"
                        e is SignedOut -> "登录已过期，进度已保存在本机"
                        else -> "进度同步失败，已保存在本机"
                    }
                    if (wait != null) {
                        report.retries++
                        scope.launch {
                            delay(wait)
                            if (enabled(report.revision) && pending[key] === report) queue.trySend(report)
                        }
                    }
                }
                if (enabled(report.revision)) account.syncIssue = pending.values.lastOrNull { it.error != null }?.error
            }
        }
    }
    private fun enabled(revision: Int) = account.syncProgress && account.user != null && account.revision == revision
    fun reset() { pending.clear() }

    suspend fun uploadLocal(clip: Clip) {
        require(clip.canUploadHistory())
        val revision = account.revision
        if (!enabled(revision)) throw ServiceError("请登录并开启同步播放进度")
        val key = clip.historyIdentity
        val prior = pending[key]
        if (prior != null && prior.error == null) throw ServiceError("进度正在同步，请稍后刷新")
        if (prior != null && (prior.clip.key != clip.key || prior.seconds != clip.reportSeconds))
            throw ServiceError("已有新的观看进度，请刷新后再试")
        pending.remove(key)
        try {
            account.submit("/x/click-interface/web/heartbeat",heartbeat(clip,requireNotNull(clip.reportSeconds)))
            if (enabled(revision)) account.syncIssue = pending.values.lastOrNull { it.error != null }?.error
        } catch (e: Exception) {
            if (enabled(revision) && prior != null && key !in pending) pending[key] = prior
            throw e
        }
    }
    fun report(revision: Int, clip: Clip, seconds: Long) {
        if (!enabled(revision) || clip.live || clip.cid <= 0) return
        val item = Report(revision,clip,seconds)
        pending.remove(clip.historyIdentity)
        pending[clip.historyIdentity] = item
        if (pending.size > 32) pending.remove(pending.keys.first())
        queue.trySend(item)
    }
    suspend fun resolve(revision: Int, source: Clip, detail: Detail, prefs: SharedPreferences,
                        onPlayerData: (Clip,JSONObject) -> Unit = { _,_ -> }): Pair<Detail,Long> {
        val c = detail.clip
        val group = c.progressGroup
        val active = pending.values.lastOrNull {
            enabled(revision) && it.revision == revision && it.clip.progressGroup == group &&
                android.os.SystemClock.elapsedRealtime()-it.created < 30000
        }
        val cloud = when {
            !enabled(revision) || c.live -> null
            source.localHistory && source.historyMs != null && source.viewedAt > 0 && source.key == c.key ->
                Bookmark(c.cid,prefs.getLong(c.key,source.historyMs),c.episode)
            active != null -> Bookmark(active.clip.cid,active.seconds*1000,active.clip.episode)
            else -> try {
                val bookmark = if (source.episode == 0L && !source.explicitPart && c.season > 0) {
                    seasonBookmark(account.get("/pgc/view/web/season/user/status?season_id=${c.season}"))
                } else {
                    val data = account.playerData(c)
                    onPlayerData(c,data)
                    playerBookmark(data)
                }
                bookmark.also {
                    android.util.Log.i("CinePerch","Progress read succeeded season=${c.season > 0} hasBookmark=${it != null}")
                }
            } catch (e: CancellationException) { throw e }
              catch (e: Exception) {
                  android.util.Log.i("CinePerch","Progress unavailable: ${e.javaClass.simpleName}")
                  null
              }
        }
        val record = if (!enabled(revision)) null else {
            cloud?.takeIf {
                !source.explicitPart || if (it.episode > 0) it.episode == c.episode else it.cid == c.cid
            } ?: source.historyMs?.let { Bookmark(source.cid,it,source.episode) }
        }
        return resumePoint(source,detail,record,prefs.getLong(group,0)) { prefs.getLong(it.key,0L) }
    }
}

// Count elapsed playing time across seeks and player rebuilds, never media position.
internal class FeedWatchTime {
    private var since: Long? = null
    private var elapsed = 0L

    fun allows(minSeconds: Int, playing: Boolean, now: Long): Boolean {
        since?.let { elapsed += now - it }
        since = if (playing) now else null
        return minSeconds >= 0 && elapsed >= minSeconds * 1000L
    }
}

internal class ProgressClock {
    private var lastLocal = Long.MIN_VALUE
    private var lastSavedPosition = Long.MIN_VALUE
    private var lastRemote = Long.MIN_VALUE
    private var lastSecond = Long.MIN_VALUE
    private var started = false

    fun update(playing: Boolean,ended: Boolean,position: Long,now: Long,force: Boolean,
               save: (Long) -> Unit, send: (Long) -> Unit, enabled: Boolean = true) {
        if (playing) started = true
        if (!enabled || !started || position <= 0 && !ended && (!force || lastLocal == Long.MIN_VALUE)) return
        val second = if (ended) -1L else position / 1000
        // Closing an already paused window must not date the old bookmark as a new view.
        val savePosition = if (ended) -1L else position
        if (savePosition != lastSavedPosition && (force || ended || lastLocal == Long.MIN_VALUE || now-lastLocal >= 5000)) {
            save(if (ended) 0L else position)
            lastSavedPosition = savePosition
            lastLocal = now
        }
        // Register the first actual second, including videos closed before the first periodic update.
        val due = if (lastRemote == Long.MIN_VALUE) second > 0 else now-lastRemote >= 15000
        if ((force || ended || due) && second != lastSecond) {
            lastRemote = now
            lastSecond = second
            send(second)
        }
    }
}
