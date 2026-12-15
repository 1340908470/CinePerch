package ink.tooru.bicobico.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.zip.InflaterInputStream
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject

internal const val LIVE_CHAT_INFO = "/xlive/web-room/v1/index/getDanmuInfo"
private const val MAX_PACKET = 2 * 1024 * 1024
private val socketClient = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
    .build()

internal fun historicalChat(row: JSONObject): Comment? {
    val text = row.str("text").takeIf { it.isNotBlank() } ?: return null
    val user = row.optJSONObject("user")
    val base = user?.optJSONObject("base")
    val name = base?.str("name").orEmpty().ifBlank { row.str("nickname") }
    val mid = user?.optLong("uid") ?: row.optLong("uid")
    val key = row.str("id_str").ifBlank { "${row.str("timeline")}:$mid:$name:$text" }
    return Comment(name,text,mid = mid,avatar = base?.str("face").orEmpty().secureUrl(),chatKey = key,
        emotes = liveEmotes(text,row.optJSONObject("emoticon"),row) + messageEmotes(row))
}

private fun liveEmotes(text: String, single: JSONObject?, extra: JSONObject?) = buildMap {
    val icons = extra?.optJSONObject("emots")
    icons?.keys()?.forEach { key ->
        val url = icons.optJSONObject(key)?.str("url").orEmpty().secureUrl()
        if (key.isNotBlank() && url.isNotBlank() && key in text) put(key,url)
    }
    single?.str("url")?.secureUrl()?.takeIf { it.isNotBlank() }?.let { put(text,it) }
}

internal fun liveMessage(json: JSONObject): Comment? {
    if (json.str("cmd").substringBefore(':') != "DANMU_MSG") return null
    val info = json.optJSONArray("info") ?: return null
    val meta = info.optJSONArray(0)
    val sender = info.optJSONArray(2)
    val details = meta?.optJSONObject(15)
    val user = details?.optJSONObject("user")
    val base = user?.optJSONObject("base")
    val name = base?.str("name").orEmpty().ifBlank { sender?.optString(1).orEmpty() }
    val mid = user?.optLong("uid") ?: sender?.optLong(0) ?: 0L
    val text = info.optString(1).takeIf { it.isNotBlank() } ?: return null
    val extra = details?.str("extra")?.takeIf { it.isNotBlank() }?.let { runCatching { JSONObject(it) }.getOrNull() }
    val id = extra?.str("id_str").orEmpty().ifBlank { "${meta?.optLong(4)}:$mid:$name:$text" }
    val emotes = liveEmotes(text,meta?.optJSONObject(13),extra)
    return Comment(name,text,mid = mid,avatar = base?.str("face").orEmpty().secureUrl(),chatKey = id,emotes = emotes)
}

internal fun mergeChat(old: List<Comment>, incoming: List<Comment>, now: Long): List<Comment> {
    val seen = old.mapTo(hashSetOf()) { it.chatKey }
    val added = incoming.filter { seen.add(it.chatKey) }.takeLast(120)
    if (added.isEmpty()) return old
    val spacing = minOf(350L, 1800L / added.size)
    val start = maxOf(now,(old.lastOrNull()?.arrival ?: 0L) + 1)
    val sequence = old.lastOrNull()?.chatSequence ?: 0L
    return (old + added.mapIndexed { index, c -> c.copy(arrival = start + index * spacing,chatSequence = sequence + index + 1) }).takeLast(200)
}

internal fun chatPacket(op: Int, body: ByteArray, version: Int = 1): ByteArray =
    ByteBuffer.allocate(16 + body.size).apply {
        putInt(capacity()); putShort(16); putShort(version.toShort()); putInt(op); putInt(1); put(body)
    }.array()

// v2 requests zlib-compressed batches. The inner messages are independently framed.
internal fun readChatPackets(bytes: ByteArray, nested: Boolean = false, emit: (Int,JSONObject) -> Unit) {
    val buffer = ByteBuffer.wrap(bytes)
    while (buffer.remaining() >= 16) {
        val start = buffer.position()
        val length = buffer.int
        val header = buffer.short.toInt()
        val version = buffer.short.toInt()
        val op = buffer.int
        if (header !in 16..length || length > MAX_PACKET || length > bytes.size - start) return
        buffer.position(start + length)
        if (op == 3) {
            emit(op,JSONObject())
            continue
        }
        if (op != 5 && op != 8) continue
        val data = bytes.copyOfRange(start + header,start + length)
        if (version == 2 && !nested) {
            val output = ByteArrayOutputStream()
            InflaterInputStream(data.inputStream()).use { zip ->
                val block = ByteArray(8192)
                while (true) {
                    val n = zip.read(block)
                    if (n < 0) break
                    if (output.size() + n > MAX_PACKET) return
                    output.write(block,0,n)
                }
            }
            readChatPackets(output.toByteArray(),true,emit)
        } else if (version == 0 || version == 1) {
            val json = runCatching { JSONObject(data.decodeToString()) }.getOrNull() ?: continue
            emit(op,json)
        }
    }
}

internal data class ChatEvent(val messages: List<Comment> = emptyList())

internal fun Account.liveMessages(room: Long, attempt: Int) = callbackFlow {
    val info = chatInfo(room)
    val endpoints = info.optJSONArray("host_list").objects()
    val hosts = endpoints.filter {
        it.str("host").matches(Regex("[A-Za-z0-9.-]+[.]chat[.]bilibili[.]com")) && it.optInt("wss_port") in 1..65535
    }
    if (hosts.isEmpty() || info.str("token").isBlank()) throw IOException()
    val endpoint = hosts[attempt % hosts.size]
    val host = endpoint.str("host") + ":" + endpoint.optInt("wss_port")
    val request = Request.Builder().url("wss://$host/sub").header("User-Agent",Bili.WEB_UA)
        .header("Origin","https://live.bilibili.com").build()
    val join = JSONObject().put("uid",user?.id ?: 0L).put("roomid",room).put("protover",2)
        .put("platform","web").put("type",2).put("key",info.str("token"))
    val connected = kotlinx.coroutines.CompletableDeferred<Unit>()
    val lastResponse = java.util.concurrent.atomic.AtomicLong(System.nanoTime())
    val socket = socketClient.newWebSocket(request,object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(chatPacket(7,join.toString().encodeToByteArray()).toByteString())
        }
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            val messages = mutableListOf<Comment>()
            try {
                readChatPackets(bytes.toByteArray()) { op, json ->
                    lastResponse.set(System.nanoTime())
                    if (op == 8) {
                        if (json.optInt("code",-1) == 0) {
                            connected.complete(Unit)
                            trySend(ChatEvent())
                            webSocket.send(chatPacket(2,byteArrayOf()).toByteString())
                        } else close(ServiceError("直播弹幕连接未获授权"))
                    } else if (op == 5) liveMessage(json)?.let(messages::add)
                }
                if (messages.isNotEmpty()) trySend(ChatEvent(messages))
            } catch (_: IOException) { close(IOException()) }
        }
        override fun onFailure(webSocket: WebSocket,t: Throwable,response: Response?) {
            close(IOException())
        }
        override fun onClosing(webSocket: WebSocket,code: Int,reason: String) {
            close(IOException())
        }
    })
    val heartbeat = launch {
        if (kotlinx.coroutines.withTimeoutOrNull(12000) { connected.await() } == null) {
            close(IOException())
            return@launch
        }
        while (true) {
            delay(30000)
            if (System.nanoTime() - lastResponse.get() > 75000000000L ||
                !socket.send(chatPacket(2,byteArrayOf()).toByteString())) {
                close(IOException())
                break
            }
        }
    }
    awaitClose { heartbeat.cancel(); socket.cancel() }
}
