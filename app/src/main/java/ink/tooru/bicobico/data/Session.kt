package ink.tooru.bicobico.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.FormBody
import okhttp3.MultipartBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val ALIAS = "bicobico.session.v1"
private const val PASSPORT = "https://passport.bilibili.com/x/passport-login/web/qrcode/"
private const val API = "https://api.bilibili.com"
private const val WEB_CONTEXT = "$API/x/frontend/finger/spi"
private const val LIVE_MESSAGE = "https://api.live.bilibili.com/msg/send"

private class Vault(context: Context) {
    private val file = File(context.noBackupFilesDir, "account.bin")
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(ALIAS, null) as? SecretKey ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
                generateKey()
            }
    }
    fun load(): String? {
        if (!file.exists()) return null
        val bytes = file.readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
    }
    fun save(cookie: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        file.writeBytes(cipher.iv + cipher.doFinal(cookie.encodeToByteArray()))
    }
    fun clear() {
        if (file.exists() && !file.delete()) {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS)
        }
    }
}

internal fun viewingPreferences(id: Long) = if (id > 0) "local_viewing_$id" else "local_viewing"

internal class Challenge(val token: String, val gt: String, val challenge: String)
internal class Proof(val token: String, val challenge: String, val validate: String, val seccode: String)
internal class SignedOut : Exception()
internal class Scan(val url: String, val key: String)
internal enum class ScanStatus { Waiting, Confirm, Expired, Done }
internal fun scanStatus(code: Int) = when (code) {
    86101 -> ScanStatus.Waiting
    86090 -> ScanStatus.Confirm
    86038 -> ScanStatus.Expired
    0 -> ScanStatus.Done
    else -> throw ServiceError("扫码未完成，请重新获取二维码")
}

internal data class Profile(val id: Long, val name: String, val face: String, val level: Int,
    val vip: String, val coins: Double, val following: Long? = null, val fans: Long? = null,
    val posts: Long? = null, val signature: String = "", val vipActive: Boolean? = null)

internal fun profile(data: JSONObject): Profile {
    if (!data.optBoolean("isLogin") || data.optLong("mid") <= 0) throw SignedOut()
    return Profile(data.getLong("mid"), data.str("uname"), data.str("face").secureUrl(),
        data.optJSONObject("level_info")?.optInt("current_level") ?: 0,
        data.optJSONObject("vip_label")?.str("text").orEmpty(), data.optDouble("money", 0.0),
        vipActive = when (data.optInt("vipStatus",data.optJSONObject("vip")?.optInt("status",-1) ?: -1)) {
            1 -> true
            0 -> false
            else -> null
        })
}

// This client never follows redirects or shares a cookie jar with covers, playback or the browser.
internal class Account(context: Context) {
    val dynamicPages = DynamicPages()
    private val preferences = context.applicationContext.getSharedPreferences("presentation",0)
    var autoHideHome by mutableStateOf(preferences.getBoolean("autoHideHome",true))
        private set
    fun updateAutoHideHome(enabled: Boolean) {
        autoHideHome = enabled
        preferences.edit().putBoolean("autoHideHome",enabled).apply()
    }
    var autoBlurHome by mutableStateOf(preferences.getBoolean("autoBlurHome",true))
        private set
    fun updateAutoBlurHome(enabled: Boolean) {
        autoBlurHome = enabled
        preferences.edit().putBoolean("autoBlurHome",enabled).apply()
    }
    var clickableAuthors by mutableStateOf(preferences.getBoolean("clickableAuthors",true))
        private set
    fun updateClickableAuthors(enabled: Boolean) {
        clickableAuthors = enabled
        preferences.edit().putBoolean("clickableAuthors",enabled).apply()
    }
    var myPageHistory by mutableStateOf(preferences.getBoolean("myPageHistory",true))
        private set
    fun updateMyPageHistory(enabled: Boolean) {
        myPageHistory = enabled
        preferences.edit().putBoolean("myPageHistory",enabled).apply()
    }
    var showBadge by mutableStateOf(preferences.getBoolean("badge", true))
        private set
    var unreadCount by mutableIntStateOf(0)
    var inboxVersion by mutableIntStateOf(0)
    val receipts = ChatReceipts()
    fun setBadge(enabled: Boolean) {
        showBadge = enabled
        preferences.edit().putBoolean("badge",enabled).apply()
    }
    var syncProgress by mutableStateOf(preferences.getBoolean("syncProgress",true))
        private set
    var syncIssue by mutableStateOf<String?>(null)
    val progress = ProgressSync(this)
    fun enableProgress(value: Boolean) {
        syncProgress = value
        syncIssue = null
        progress.reset()
        preferences.edit().putBoolean("syncProgress",value).apply()
    }
    // In-memory projections of acknowledged server actions. They expire with this session.
    var hidden by mutableStateOf(emptySet<String>())
        private set
    fun blocked(mid: Long, value: Boolean) {
        hidden = if (value) hidden + "mid:$mid" else hidden - "mid:$mid"
    }
    var feedback by mutableStateOf(emptySet<String>())
        private set
    suspend fun dislike(clip: Clip,reason: Int) {
        submit("/x/web-interface/feedback/dislike",feedbackFields(clip,reason))
        feedback = feedback + if (reason == 4) "mid:${clip.mid}" else clip.key
    }
    fun reloadPreferences() {
        unreadCount = 0
        progress.reset()
        syncIssue = null
        hidden = emptySet()
        feedback = emptySet()
        preferences.edit().remove("hidden_${user?.id ?: 0}").apply()
    }
    private val vault = Vault(context.applicationContext)
    private val http = Bili.client.newBuilder().followRedirects(false).followSslRedirects(false).build()
    private val resumeHttp = http.newBuilder().callTimeout(2100,java.util.concurrent.TimeUnit.MILLISECONDS).build()
    // Keep the server-issued web client context separate from login and playback.
    private val webContextLock = Mutex()
    private val navLock = Mutex()
    private val debugProfile = context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
    private var webContext: String? = null
    private var webContextRetryMs = 0L
    private suspend fun profileContext(): String = webContextLock.withLock {
        webContext?.let { return@withLock it }
        val now = System.nanoTime() / 1_000_000
        if (now < webContextRetryMs) return@withLock ""
        try {
            val data = execute(WEB_CONTEXT,null,null,"").first
            val context = webClientCookies(data)
            if (context.isNotEmpty()) webContext = context else webContextRetryMs = now + 60000
            context
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            webContextRetryMs = now + 60000
            ""
        }
    }

    private var cookie: String? = null
    private var wbiImages: JSONObject? = null
    var user by mutableStateOf<Profile?>(null)
        private set
    var checking by mutableStateOf(true)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var revision by mutableIntStateOf(0)
        private set

    private suspend fun fetch(url: String, auth: String? = null, fields: Map<String, String>? = null): Pair<JSONObject,List<Cookie>> {
        val profileRequest = fields == null && url.startsWith("$API/") && isProfileEndpoint(url.toHttpUrl())
        if (!profileRequest) return execute(url,auth,fields,"")
        val session = revision
        val clientCookies = profileContext()
        if (session != revision || (auth != null && auth != cookie)) throw CancellationException()
        return execute(url,auth,null,clientCookies)
    }

    private suspend fun execute(url: String, auth: String?, fields: Map<String,String>?, clientCookies: String,
                                upload: MultipartBody? = null) =
        withContext(Dispatchers.IO) {
            val chat = url.startsWith("$CHAT/") || upload != null
            val agent = if (chat || url == WEB_CONTEXT || "/player/wbi/v2?" in url || "/heartbeat" in url || "/feedback/dislike" in url || url.startsWith("$LIVE_API/") || ("playurl?" in url && "fnval=4048" in url) || "/search/type?" in url || "/videoshot?" in url || "/space/wbi/" in url || url.startsWith("$API/x/polymer/web-dynamic/")) Bili.WEB_UA else Bili.UA
            val request = Request.Builder().url(url).header("User-Agent", agent)
                .header("Accept", "application/json, text/plain, */*")
                .header("Referer", when {
                    chat -> "https://message.bilibili.com/"
                    url.startsWith("$LIVE_API/") -> "https://live.bilibili.com/"
                    "/search/type?" in url -> "https://search.bilibili.com/"
                    "/feed/space?" in url ->
                        "https://space.bilibili.com/${url.toHttpUrl().queryParameter("host_mid")}/dynamic"
                    "/space/wbi/arc/search?" in url ->
                        "https://space.bilibili.com/${url.toHttpUrl().queryParameter("mid")}"
                    url.startsWith("$API/x/polymer/web-dynamic/") -> "https://t.bilibili.com/"
                    else -> "https://www.bilibili.com/"
                }).apply {
                    if (chat) header("Origin","https://message.bilibili.com")
                    if (upload != null) post(upload)
                    if ("/feed/space?" in url || "/space/wbi/arc/search?" in url)
                        header("Origin","https://space.bilibili.com")
                    fields?.let { params -> post(FormBody.Builder().apply { params.forEach { (k,v) -> add(k,v) } }.build()) }
                    if (auth != null) {
                        require(url.startsWith("$API/") || url.startsWith("https://api.vc.bilibili.com/") ||
                            url.startsWith("https://message.bilibili.com/") || (fields == null && url.startsWith("$LIVE_API/")) || (fields != null && url.startsWith("$LIVE_MESSAGE?")))
                    }
                    val cookies = listOfNotNull(auth,clientCookies.takeIf { it.isNotEmpty() })
                    if (cookies.isNotEmpty()) header("Cookie",cookies.joinToString("; "))
                }.build()
            val resume = url == WEB_CONTEXT || "/player/wbi/v2?" in url || "/player/v2?" in url || "/season/user/status?" in url
            (if (resume) resumeHttp else http).newCall(request).execute().use { response ->
                val feed = url.startsWith("$API/x/polymer/web-dynamic/") && "/feed/" in url
                val profileSource = when {
                    feed && request.url.encodedPath.endsWith("/space") -> "space"
                    feed && request.url.queryParameter("host_mid") != null -> "author"
                    feed -> "following"
                    "/arc/search?" in url -> "uploads"
                    else -> null
                }
                // Only log coarse outcomes. Request URLs, account IDs and response bodies stay private.
                fun trace(code: Int?, data: JSONObject?) {
                    if (profileSource == null || !debugProfile) return
                    val count = if (profileSource == "uploads") data?.optJSONObject("list")?.optJSONArray("vlist")?.length()
                        else data?.optJSONArray("items")?.length()
                    android.util.Log.i("BiCoBiCo","ProfileFeed source=$profileSource signedIn=${auth != null} web=${clientCookies.isNotEmpty()} " +
                        "http=${response.code} code=$code items=$count more=${data?.optBoolean("has_more")} append=${!request.url.queryParameter("offset").isNullOrEmpty()}")
                }
                if (!response.isSuccessful) trace(null,null)
                if (feed) feedLimit(response.code,response.header("Retry-After"))?.let { throw it }
                if (!response.isSuccessful) throw ServiceError("请求失败 · HTTP ${response.code}",response.code)
                val root = JSONObject(response.body?.string() ?: throw IOException())
                if (url == "$API/x/web-interface/nav") {
                    // The public navigation response also supplies image metadata to signed-out viewers.
                    wbiImages = root.optJSONObject("data")?.optJSONObject("wbi_img")
                }
                val code = root.optInt("code",-1)
                trace(code,root.optJSONObject("data"))
                if (feed) feedLimit(code,response.header("Retry-After"))?.let { throw it }
                when (code) {
                    0 -> Unit
                    -101 -> throw SignedOut()
                    -352, -412 -> throw ServiceError("访问暂时受限，请稍后重试",code)
                    else -> throw ServiceError(root.str("message").take(60).ifBlank { "暂时无法加载" },code)
                }
                (root.optJSONObject("data") ?: root.optJSONObject("result") ?: JSONObject().put("items", root.optJSONArray("data"))) to Cookie.parseAll(request.url, response.headers)
            }
        }

    suspend fun begin(): Scan {
        val j = fetch(PASSPORT + "generate").first
        val url = j.getString("url").toHttpUrl()
        require(url.isHttps && (url.host == "bilibili.com" || url.host.endsWith(".bilibili.com")))
        return Scan(url.toString(), j.getString("qrcode_key"))
    }

    suspend fun poll(scan: Scan): ScanStatus {
        val url = (PASSPORT + "poll").toHttpUrl().newBuilder().addQueryParameter("qrcode_key", scan.key).build()
        val (data, cookies) = fetch(url.toString())
        val status = scanStatus(data.getInt("code"))
        if (status == ScanStatus.Done) signIn(cookies)
        return status
    }

    private suspend fun signIn(cookies: List<Cookie>) {
        val session = cookies.lastOrNull { it.name == "SESSDATA" && it.value.isNotBlank() }
            ?: throw ServiceError("未完成验证，请重试或使用扫码登录")
        val csrf = cookies.lastOrNull { it.name == "bili_jct" }?.value
        val value = "SESSDATA=" + session.value + if (csrf.isNullOrBlank()) "" else "; bili_jct=$csrf"
        val verified = profile(fetch("$API/x/web-interface/nav", value).first)
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) { vault.save(value) }
            dynamicPages.clear()
            receipts.clear()
            cookie = value
            user = verified
            revision++
            problem = null
        }
    }

    suspend fun challenge(): Challenge {
        val data = fetch("https://passport.bilibili.com/x/passport-login/captcha?source=main_web").first
        val gt = data.getJSONObject("geetest")
        return Challenge(data.getString("token"), gt.getString("gt"), gt.getString("challenge"))
    }

    suspend fun sms(phone: String, proof: Proof): String {
        val result = fetch("https://passport.bilibili.com/x/passport-login/web/sms/send", fields = mapOf(
            "cid" to "86", "tel" to phone, "source" to "main_web", "token" to proof.token,
            "challenge" to proof.challenge, "validate" to proof.validate, "seccode" to proof.seccode)).first
        return result.str("captcha_key").ifEmpty { throw ServiceError("短信未发送，请稍后重试") }
    }

    suspend fun login(phone: String, code: String, key: String) {
        val (data, cookies) = fetch("https://passport.bilibili.com/x/passport-login/web/login/sms",
            fields = mapOf("cid" to "86", "tel" to phone, "code" to code, "captcha_key" to key,
                "source" to "main_web", "keep" to "true"))
        if (data.optInt("status") != 0) throw ServiceError("账号需要进一步验证，请使用扫码登录")
        signIn(cookies)
    }

    internal suspend fun liveRead(path: String, query: String): JSONObject {
        require(path in setOf(LIVE_INDEX,LIVE_FOLLOW,LIVE_PLAY,LIVE_CHAT_INFO,"/room/v1/Room/playUrl"))
        val auth = if (user != null) cookie else null
        val data = fetch("$LIVE_API$path?$query",auth).first
        if (auth != null && auth != cookie) throw CancellationException()
        return data
    }

    suspend fun read(path: String) = if (user == null) fetch(API + path).first else get(path)

    private suspend fun ensureWebImages() = navLock.withLock {
        if (wbiImages == null) {
            // A public navigation response also contains the web metadata for visitors.
            try { fetch("$API/x/web-interface/nav",cookie) }
            catch (e: SignedOut) { if (wbiImages == null) throw e }
        }
    }

    internal suspend fun profileQuery(fields: Map<String,String>): String {
        ensureWebImages()
        return webQuery(fields) ?: throw ServiceError("暂时无法获取动态，请稍后刷新")
    }

    internal suspend fun chatInfo(room: Long): JSONObject {
        ensureWebImages()
        val query = webQuery(mapOf("id" to room.toString(),"web_location" to "444.8"))
            ?: throw ServiceError("暂时无法连接直播弹幕")
        return liveRead(LIVE_CHAT_INFO,query)
    }

    fun webQuery(params: Map<String,String>) = wbiImages?.let { videoQuery(params,it,System.currentTimeMillis()/1000) }

    suspend fun videoFormats(clip: Clip, quality: Int): JSONObject {
        val fields = mapOf("bvid" to clip.bvid,"cid" to clip.cid.toString(),"qn" to quality.toString(),
            "fnval" to "4048","fourk" to "1","fnver" to "0","web_location" to "1315873")
        val keys = wbiImages
        if (keys != null) {
            val query = videoQuery(fields,keys,System.currentTimeMillis()/1000)
            if (query != null && user != null) return get("/x/player/wbi/playurl?$query")
        }
        return read("/x/player/playurl?" + fields.entries.joinToString("&") { "${it.key}=${it.value}" })
    }

    private val chatDevice = java.util.UUID.randomUUID().toString().uppercase()

    suspend fun sendChatImage(peer: Long, bytes: ByteArray) {
        val auth = cookie ?: throw SignedOut()
        val owner = revision
        val csrf = auth.substringAfter("; bili_jct=", "")
        if (csrf.isBlank()) throw ServiceError("请重新登录后发送图片")
        val info = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size,info)
        val mime = info.outMimeType ?: throw ServiceError("无法读取图片")
        val ext = mime.substringAfter('/')
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("biz","im").addFormDataPart("csrf",csrf)
            .addFormDataPart("file_up","image.$ext",bytes.toRequestBody(mime.toMediaType())).build()
        val data = execute("$API/x/dynamic/feed/draw/upload_bfs",auth,null,"",form).first
        if (owner != revision || auth != cookie) throw CancellationException()
        val url = messageImage(data.str("image_url"))
        if (url.isEmpty()) throw ServiceError("未获取到图片地址，请重试")
        val payload = JSONObject().put("url",url).put("width",data.optInt("image_width",info.outWidth))
            .put("height",data.optInt("image_height",info.outHeight)).put("imageType",ext)
            .put("original",1).put("size",data.optDouble("img_size",bytes.size/1024.0))
        changeChat(peer,ChatAction.IMAGE,content = payload.toString())
    }

    suspend fun changeChat(peer: Long, action: ChatAction, seq: Long = 0, content: String = "",
                           reportReason: Int = 0): JSONObject {
        val auth = cookie ?: throw SignedOut()
        val me = user ?: throw SignedOut()
        val csrf = auth.substringAfter("; bili_jct=", "")
        if (csrf.isBlank()) throw ServiceError("请重新登录后操作私信")
        val request = chatRequest(me.id,peer,action,seq,content,csrf,chatDevice,System.currentTimeMillis()/1000,reportReason)
        ensureWebImages()
        if (auth != cookie || me.id != user?.id) throw CancellationException()
        val signed = webQuery(request.query ?: request.body) ?: throw ServiceError("暂时无法提交私信操作，请刷新后重试")
        // Keep CSRF and message content out of URLs. Session operations use a signed form.
        val suffix = if (request.query == null) "" else "?$signed"
        val body = if (request.query != null) request.body else request.body + signed.split('&').filter {
            it.startsWith("wts=") || it.startsWith("w_rid=")
        }.associate { it.substringBefore('=') to it.substringAfter('=') }
        val data = fetch("$CHAT/${request.path}$suffix",auth,body).first
        if (auth != cookie || me.id != user?.id) throw CancellationException()
        return data
    }

    suspend fun messageData(url: String): JSONObject {
        val auth = cookie ?: throw SignedOut()
        val data = fetch(url, auth).first
        if (auth != cookie) throw CancellationException()
        return data
    }

    suspend fun submit(path: String, fields: Map<String, String>) : JSONObject {
        val auth = cookie ?: throw ServiceError("请先在「我的」登录")
        val csrf = auth.substringAfter("; bili_jct=", "")
        if (csrf.isBlank()) throw ServiceError("旧登录缺少操作凭据，请在「我的」重新登录")
        val live = path == LIVE_MESSAGE
        val url = if (live) {
            val query = webQuery(mapOf("web_location" to "444.8")) ?: throw ServiceError("请刷新登录信息后重试")
            "$LIVE_MESSAGE?$query"
        } else API + path
        val params = fields + ("csrf" to csrf)
        val data = fetch(url,auth,if (live) params + ("csrf_token" to csrf) else params).first
        if (auth != cookie) throw CancellationException()
        return data
    }

    suspend fun sendDanmaku(clip: Clip, message: String, progress: Long) {
        submit(if (clip.live) LIVE_MESSAGE else "/x/v2/dm/post",
            danmakuFields(clip,message,progress,System.currentTimeMillis()))
    }

    suspend fun restore() {
        checking = true
        problem = null
        try {
            val saved = withContext(Dispatchers.IO) { vault.load() } ?: return
            val verified = profile(fetch("$API/x/web-interface/nav", saved).first)
            dynamicPages.clear()
            cookie = saved
            user = verified
            revision++
        } catch (e: SignedOut) {
            logout()
            problem = "登录已过期，请重新扫码"
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { problem = "无法恢复登录，请重试或重新扫码" }
        finally { checking = false }
    }

    fun logout() {
        receipts.clear()
        dynamicPages.clear()
        vault.clear()
        cookie = null
        wbiImages = null
        user = null
        problem = null
        revision++
    }

    suspend fun get(path: String): JSONObject {
        val auth = cookie ?: throw SignedOut()
        return try {
            val result = fetch(API + path, auth).first
            if (cookie != auth) throw CancellationException()
            result
        } catch (e: IOException) {
            throw ServiceError(when (e) {
                is java.net.SocketTimeoutException -> "请求超时，请重试"
                is java.net.UnknownHostException -> "无法连接到哔哩哔哩"
                else -> "网络连接失败 · ${e.javaClass.simpleName}"
            }, cause = e)
        } catch (e: SignedOut) {
            if (cookie == auth) {
                logout()
                problem = "登录已过期，请重新扫码"
            }
            throw e
        }
    }

    suspend fun enrich() {
        val current = user ?: return
        val stats = get("/x/web-interface/nav/stat")
        if (user?.id != current.id) return
        user = current.copy(following = stats.optLong("following"), fans = stats.optLong("follower"),
            posts = stats.optLong("dynamic_count"))
        val card = get("/x/web-interface/card?mid=${current.id}").optJSONObject("card")
        if (user?.id == current.id) user = user?.copy(signature = card?.str("sign").orEmpty())
    }
}
