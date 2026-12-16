package ink.tooru.bicobico.data

import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class Message(val author: String, val mid: Long, val avatar: String,
    val text: String, val time: Long, val bvid: String = "", val conversation: Long = 0,
    val pictures: List<Picture> = emptyList(), val emotes: Map<String,String> = emptyMap(),
    val seq: Long = 0, val unread: Int = 0, val quote: String = "", val kind: Int = 0,
    val episode: Long = 0, val room: Long = 0, val key: String = "",
    val cards: List<MessageCard> = emptyList(), val acknowledged: Long = 0,
    val pinned: Boolean = false, val muted: Boolean = false, val withdrawn: Boolean = false)

internal val Message.inboxKey: String? get() = when {
    conversation > 0 -> "chat:$conversation"
    key.isNotEmpty() -> "notice:$key"
    else -> null
}

internal data class MessageCard(val title: String, val subtitle: String, val cover: String, val bvid: String)

internal data class MessagePage(val items: List<Message>, val next: Long? = null)

internal const val CHAT = "https://api.vc.bilibili.com"
private val videoId = Regex("BV[0-9A-Za-z]{10}")
private fun String.json() = if (trimStart().startsWith("{")) runCatching { JSONObject(this) }.getOrNull() else null
private fun JSONObject.value(vararg names: String) = names.firstNotNullOfOrNull {
    (opt(it) as? String)?.takeIf(String::isNotBlank)
}.orEmpty()

internal fun messageImage(raw: String): String {
    val url = runCatching { raw.secureUrl().toHttpUrl() }.getOrNull() ?: return ""
    return if (listOf("hdslb.com","biliimg.com","bilibili.com","biligame.com").any {
        url.host == it || url.host.endsWith(".$it")
    }) url.toString() else ""
}

internal fun messageEmotes(vararg sources: JSONObject?): Map<String,String> = buildMap {
    fun add(item: JSONObject, fallback: String = "") {
        val text = item.value("text","name","emoji").ifBlank { fallback }
        val url = messageImage(item.value("gif_url","url","icon_url"))
        if (text.isNotBlank() && url.isNotEmpty()) put(text,url)
    }
    for (source in sources) {
        if (source == null) continue
        for (name in listOf("e_infos","emote","emotes","emoji_info","emoticons","emojis","emote_info")) {
            source.optJSONArray(name).objects().forEach { add(it) }
            source.optJSONObject(name)?.let { map ->
                for (key in map.keys()) map.optJSONObject(key)?.let { add(it,key) }
            }
        }
        source.optJSONArray("rich_text_nodes").objects().forEach { node ->
            node.optJSONObject("emoji")?.let { add(it,node.str("text")) }
        }
    }
}

private fun messagePictures(vararg sources: JSONObject?): List<Picture> {
    val images = linkedMapOf<String,Picture>()
    fun add(url: String, meta: JSONObject) {
        val safe = messageImage(url)
        if (safe.isEmpty()) return
        val width = meta.optInt("width",meta.optInt("img_width",1)).coerceAtLeast(1)
        val height = meta.optInt("height",meta.optInt("img_height",1)).coerceAtLeast(1)
        images[safe] = Picture(safe,width.toFloat()/height)
    }
    for (b in sources) {
        if (b == null) continue
        add(b.value("pic_url","cover","thumb","image_url","img_src","image","pic"),b)
        for (name in listOf("pictures","image_urls","images","pics")) {
            val list = b.optJSONArray(name) ?: continue
            for (index in 0 until list.length()) {
                val meta = list.optJSONObject(index)
                if (meta == null) add(list.optString(index),b)
                else add(meta.value("url","img_src","src","pic_url","cover","img_url"),meta)
            }
        }
    }
    return images.values.toList()
}

private fun timestamp(j: JSONObject, kind: Inbox): Long {
    val raw = j.optLong(kind.path+"_time",j.optLong("time_at",j.optLong("time")))
    if (raw > 0) return if (raw > 100000000000L) raw/1000 else raw
    return runCatching {
        LocalDateTime.parse(j.str("time_at"),DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
            .atZone(ZoneId.of("Asia/Shanghai")).toEpochSecond()
    }.getOrDefault(0)
}

internal fun inboxItems(data: JSONObject, kind: Inbox): List<Message> {
    val items = (data.optJSONArray("items") ?: data.optJSONObject("total")?.optJSONArray("items")
        ?: data.optJSONArray("system_notify_list")).objects()
    return items.map { j ->
        val person = j.optJSONObject("user") ?: j.optJSONArray("users")?.optJSONObject(0)
        val item = j.optJSONObject("item")
        val content = j.optJSONObject("content") ?: j.str("content").json()
        val description = content?.value("web","text","content","title") ?: j.value("content")
        val text = listOf(j.str("title"),description,item?.value("source_content","content"),
            item?.str("title"),item?.str("name"),item?.str("desc"))
            .filterNotNull().filter { it.isNotBlank() }.distinct().joinToString("\n")
        val uri = listOf(item?.str("uri"),item?.str("native_uri"),item?.str("bvid"),description).joinToString(" ")
        val quote = item?.value("target_reply_content","root_reply_content").orEmpty()
        Message(person?.value("nickname","uname","name").orEmpty().ifBlank { kind.label },person?.optLong("mid") ?: 0,
            person?.value("avatar","face")?.secureUrl().orEmpty(),text.ifBlank { kind.label },timestamp(j,kind),
            videoId.find(uri)?.value.orEmpty(),pictures = messagePictures(item,content,j),
            emotes = messageEmotes(data,j,item,content),quote = quote.takeUnless { it == text }.orEmpty(),key = j.str("id"))
    }
}

internal fun chatMessage(j: JSONObject, peer: Message, me: Profile, icons: Map<String,String>): Message {
    val mid = j.optLong("sender_uid",peer.mid)
    val mine = mid == me.id
    val type = j.optInt("msg_type")
    val base = Message(if (mine) "我" else peer.author,mid,if (mine) me.face else peer.avatar,
        "",j.optLong("timestamp"),seq = j.optLong("msg_seqno"),kind = type,key = j.str("msg_key"))
    if (j.optInt("msg_status") != 0 || type == 5) return base.copy(text = "消息已撤回",withdrawn = true)
    val raw = j.value("content")
    val body = j.optJSONObject("content") ?: raw.json() ?: JSONObject()
    val attached = body.optJSONObject("attach_msg")
    val nested = body.value("content")
    val parts = if (nested.trimStart().startsWith("[")) runCatching {
        JSONArray(nested).objects().mapNotNull { it.value("text","content").takeIf(String::isNotBlank) }
    }.getOrNull().orEmpty() else emptyList()
    val cards = body.optJSONArray("sub_cards").objects().mapNotNull { entry ->
        val title = entry.value("field1","title")
        val cover = messageImage(entry.value("cover_url","cover","pic_url"))
        val bvid = videoId.find(entry.value("bvid","jump_url","jump_uri"))?.value.orEmpty()
        if (title.isEmpty() && cover.isEmpty() && bvid.isEmpty()) null else MessageCard(
            title,listOf(entry.value("field2","desc"),entry.value("field3")).filter(String::isNotBlank).joinToString(" · "),cover,bvid)
    }
    val text = listOf(body.value("title","main_title"),parts.joinToString("\n").ifBlank { nested },
        body.value("text","summary","headline","desc"),attached?.value("content"),body.value("author"))
        .filterNotNull().filter(String::isNotBlank).distinct().joinToString("\n")
    val pictures = messagePictures(body,attached).toMutableList()
    if (type in setOf(2,6,13) || (body.has("width") && body.has("height"))) {
        val image = messageImage(body.value("url","pic_url"))
        if (image.isNotEmpty() && pictures.none { it.url == image }) pictures.add(Picture(image,
            body.optInt("width",1).coerceAtLeast(1).toFloat()/body.optInt("height",1).coerceAtLeast(1)))
    }
    val target = listOf(body.value("bvid"),body.value("jump_uri","jump_url","url"),text).joinToString(" ")
    val caption = text.ifBlank {
        when {
            pictures.isNotEmpty() || cards.isNotEmpty() -> ""
            type == 1 && !raw.trimStart().startsWith("{") -> raw
            type == 2 || type == 6 -> "图片暂不可用"
            else -> "暂不支持此类消息"
        }
    }
    val content = caption + cards.joinToString { it.title + it.subtitle }
    return base.copy(text = caption,bvid = videoId.find(target)?.value.orEmpty(),
        pictures = pictures,cards = cards,emotes = (icons + messageEmotes(j,body,attached)).filterKeys { it in content },
        episode = if (type == 7 && body.optInt("source") == 11) body.optLong("id") else 0,
        room = if (body.str("source") == "直播") body.optLong("sourceID") else 0)
}

internal fun chatPage(data: JSONObject, peer: Message, me: Profile, before: Long?): MessagePage {
    val icons = messageEmotes(data)
    val raw = data.optJSONArray("messages").objects()
    val messages = raw.map { chatMessage(it,peer,me,icons) }.sortedWith(compareBy({ it.seq },{ it.time }))
    val more = data.optInt("has_more",if (data.optBoolean("has_more",raw.size >= 30)) 1 else 0) == 1
    val next = messages.map { it.seq }.filter { it > 0 }.minOrNull()?.takeIf { more && (before == null || it < before) }
    return MessagePage(messages,next)
}

private suspend fun Account.chatData(path: String,fields: Map<String,String>): JSONObject {
    val params = fields + mapOf("build" to "0","mobi_app" to "web")
    val query = webQuery(params) ?: params.entries.joinToString("&") { it.key + "=" + it.value }
    return messageData("$CHAT/$path?$query")
}

internal suspend fun Account.conversation(peer: Message, before: Long?): MessagePage {
    val me = user ?: throw SignedOut()
    require(peer.conversation > 0)
    val fields = mutableMapOf("talker_id" to peer.conversation.toString(),"session_type" to "1",
        "size" to "30","sender_device_id" to "1","web_location" to "333.1296")
    if (before != null) fields["end_seqno"] = before.toString()
    return chatPage(chatData("svr_sync/v1/svr_sync/fetch_session_msgs",fields),peer,me,before)
}

internal suspend fun Account.inbox(kind: Inbox, before: Long? = null): MessagePage {
    if (kind == Inbox.SYSTEM) {
        val data = messageData("https://message.bilibili.com/x/sys-msg/query_notify_list?page_size=20"+
            (before?.let { "&cursor=$it" } ?: ""))
        val messages = inboxItems(data,kind)
        val next = data.optJSONArray("system_notify_list").objects().lastOrNull()?.optLong("cursor")
        return MessagePage(messages,next?.takeIf { it > 0 && it != before && messages.size >= 20 })
    }
    if (kind != Inbox.PRIVATE) return MessagePage(inboxItems(get("/x/msgfeed/"+kind.path+"?platform=web&build=0&mobi_app=web"),kind))
    val me = user ?: throw SignedOut()
    val fields = mutableMapOf("session_type" to "1","group_fold" to "1","unfollow_fold" to "0",
        "sort_rule" to "2","size" to "20")
    if (before != null) fields["end_ts"] = before.toString()
    val data = chatData("session_svr/v1/session_svr/get_sessions",fields)
    val sessions = data.optJSONArray("session_list").objects().filter {
        it.optLong("talker_id") > 0 && it.optInt("session_type",1) == 1
    }
    if (sessions.isEmpty()) return MessagePage(emptyList())
    val ids = sessions.joinToString(",") { it.optLong("talker_id").toString() }
    val people = try {
        chatData("account/v1/user/cards",mapOf("uids" to ids)).optJSONArray("items")
            .objects().associateBy { it.optLong("mid") }
    } catch (e: CancellationException) { throw e }
      catch (_: Exception) { emptyMap() }
    if (user?.id != me.id) throw CancellationException()
    val icons = messageEmotes(data)
    val rows = sessions.map { session ->
        val id = session.optLong("talker_id")
        val person = people[id] ?: session.optJSONObject("account_info")
        val peer = Message(person?.value("name","uname").orEmpty().ifBlank { "私信会话" },id,
            person?.str("face")?.secureUrl().orEmpty(),"",session.optLong("session_ts")/1000000,
            conversation = id, unread = session.optInt("unread_count").coerceAtLeast(0),
            seq = maxOf(session.optLong("max_seqno"),session.optJSONObject("last_msg")?.optLong("msg_seqno") ?: 0L),
            acknowledged = session.optLong("ack_seqno"), pinned = session.optLong("top_ts") > 0,
            muted = session.optInt("is_dnd") == 1 || session.optBoolean("is_dnd"))
        val last = session.optJSONObject("last_msg") ?: return@map peer
        val preview = chatMessage(last,peer,me,icons)
        peer.copy(text = preview.text.ifBlank { preview.cards.firstOrNull()?.title.orEmpty() },emotes = preview.emotes,
            pictures = preview.pictures.ifEmpty { preview.cards.firstOrNull()?.cover?.takeIf(String::isNotBlank)
                ?.let { listOf(Picture(it,16f/9)) }.orEmpty() })
    }
    val next = sessions.last().optLong("session_ts").takeIf { it > 0 && it != before && data.optInt("has_more",if (rows.size >= 20) 1 else 0) == 1 }
    return MessagePage(rows,next)
}
