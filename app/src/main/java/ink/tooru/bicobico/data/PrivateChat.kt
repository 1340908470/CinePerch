package ink.tooru.bicobico.data

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.*
import org.json.JSONObject

internal enum class ChatAction(val path: String) {
    READ("session_svr/v1/session_svr/update_ack"),
    PIN("session_svr/v1/session_svr/set_top"), UNPIN(PIN.path),
    MUTE("link_setting/v1/link_setting/set_msg_dnd"), UNMUTE(MUTE.path),
    REMOVE("session_svr/v1/session_svr/remove_session"),
    SEND("web_im/v1/web_im/send_msg"), IMAGE(SEND.path), RECALL(SEND.path),
    REPORT("x/bplus/im/report/add")
}

internal val reportReasons = mapOf(1 to "色情低俗",2 to "政治敏感",3 to "违法有害",
    4 to "广告骚扰",5 to "人身攻击",6 to "诈骗")

internal data class ChatRequest(val path: String, val body: Map<String,String>, val query: Map<String,String>? = null)

internal fun chatRequest(me: Long, peer: Long, action: ChatAction, seq: Long, content: String,
                         csrf: String, device: String, now: Long, reportReason: Int = 0): ChatRequest {
    require(me > 0 && peer > 0 && csrf.isNotBlank())
    val common = mapOf("build" to "0", "mobi_app" to "web", "csrf" to csrf, "csrf_token" to csrf)
    val session = common + mapOf("talker_id" to peer.toString(), "session_type" to "1")
    val fields = when (action) {
        ChatAction.READ -> {
            require(seq > 0)
            session + ("ack_seqno" to seq.toString())
        }
        ChatAction.PIN, ChatAction.UNPIN -> session + ("op_type" to if (action == ChatAction.PIN) "0" else "1")
        ChatAction.MUTE, ChatAction.UNMUTE -> common + mapOf("uid" to me.toString(),
            "dnd_uid" to peer.toString(), "setting" to if (action == ChatAction.MUTE) "1" else "0")
        ChatAction.REMOVE -> session
        ChatAction.REPORT -> {
            val reason = reportReasons.getValue(reportReason)
            require(content.isNotEmpty() && content.all { it in '0'..'9' })
            common + mapOf("biz_code" to "4","module" to "604","accused_uid" to peer.toString(),
                "object_id" to peer.toString(),"reason_type" to reportReason.toString(),"reason_desc" to reason,
                "comment" to JSONObject().put("group_id",0).put("msg_key",content).toString(),
                "extra" to """{"msg_keys":[]}""")
        }
        ChatAction.SEND, ChatAction.IMAGE, ChatAction.RECALL -> {
            val recall = action == ChatAction.RECALL
            require(content.isNotBlank())
            if (recall) require(content.all { it in '0'..'9' })
            val payload = if (action == ChatAction.SEND) JSONObject().put("content",content).toString() else content
            if (payload.encodeToByteArray().size > 2000) throw ServiceError("私信过长，请分段发送")
            val query = mapOf("w_sender_uid" to me.toString(),"w_receiver_id" to peer.toString(),"w_dev_id" to device)
            return ChatRequest(action.path,common + mapOf(
                "msg[sender_uid]" to me.toString(),"msg[receiver_id]" to peer.toString(),
                "msg[receiver_type]" to "1","msg[msg_type]" to when {
                    recall -> "5"
                    action == ChatAction.IMAGE -> "2"
                    else -> "1"
                },
                "msg[msg_status]" to "0","msg[dev_id]" to device,"msg[timestamp]" to now.toString(),
                "msg[new_face_version]" to "1","msg[content]" to payload,"from_firework" to "0"),query)
        }
    }
    return ChatRequest(action.path,fields)
}

internal val Message.chatKey get() = when {
    seq > 0 -> "seq:$seq"
    key.isNotBlank() && key != "0" -> "key:$key"
    else -> "$time:$mid:$text"
}

internal fun Message.retracted() = copy(text = "消息已撤回", withdrawn = true, pictures = emptyList(),
    cards = emptyList(), emotes = emptyMap(), quote = "", bvid = "", room = 0, episode = 0)

internal fun mergeChat(current: List<Message>, page: List<Message>): List<Message> {
    val withdrawn = current.filter { it.withdrawn }.associateBy { it.chatKey }
    return (page + current).distinctBy { it.chatKey }.map { withdrawn[it.chatKey] ?: it }.sortedByDescending { it.seq }
}

internal fun Message.withPreview(latest: Message, me: Long): Message {
    if (latest.seq < seq) return this
    return copy(seq = latest.seq, time = latest.time, text = latest.text.ifBlank {
        latest.cards.firstOrNull()?.title ?: if (latest.pictures.isNotEmpty()) "[图片]" else ""
    }, pictures = latest.pictures, emotes = latest.emotes,
        unread = if (latest.seq > seq && latest.mid != me) unread + 1 else unread)
}

// Keep a confirmed watermark separate from in-flight reads. A stale list must not
// restore an old badge, and a newer incoming message must never be hidden by it.
internal class ChatReceipts(private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)) {
    private val confirmed = mutableStateMapOf<Long,Long>()
    private val pending = mutableMapOf<Long,Long>()
    val errors = mutableStateMapOf<Long,Exception>()
    private var generation = 0

    fun project(peer: Message): Message {
        val through = maxOf(confirmed[peer.conversation] ?: 0L,peer.acknowledged)
        return if (peer.seq in 1..through) peer.copy(unread = 0, acknowledged = maxOf(peer.acknowledged,through)) else peer
    }

    fun read(peer: Message, seq: Long, send: suspend (Long) -> Unit, onSuccess: () -> Unit) {
        val id = peer.conversation
        if (id <= 0 || seq <= maxOf(peer.acknowledged, confirmed[id] ?: 0L)) return
        errors.remove(id)
        val previous = pending.put(id,maxOf(seq,pending[id] ?: 0L))
        if (previous != null) return
        val owner = generation
        scope.launch {
            try {
                while (true) {
                    val target = pending.getValue(id)
                    send(target)
                    ensureActive()
                    confirmed[id] = target
                    onSuccess()
                    if (pending[id] == target) break
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (owner == generation) errors[id] = e }
            finally { if (owner == generation) pending.remove(id) }
        }
    }

    fun clear() {
        generation++
        scope.coroutineContext.cancelChildren()
        pending.clear()
        confirmed.clear()
        errors.clear()
    }
}
