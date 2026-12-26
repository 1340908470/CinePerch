package ink.tooru.bicobico.content

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.isFinite
import androidx.compose.ui.platform.LocalContext
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.*
import androidx.compose.ui.semantics.*
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.layout.zOffset
import ink.tooru.bicobico.player.ScreenGeometry
import ink.tooru.bicobico.player.panelOpacity
import ink.tooru.bicobico.player.videoBrightness
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.StereoTuning
import ink.tooru.bicobico.player.stereoDisparity
import ink.tooru.bicobico.player.Playback
import ink.tooru.bicobico.player.AudioMode
import ink.tooru.bicobico.player.SkipPolicy
import ink.tooru.bicobico.player.SkipMode
import ink.tooru.bicobico.player.TimelineOptions
import ink.tooru.bicobico.player.TopBarMode
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import okhttp3.Request
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

internal object DanmakuDefaults {
    const val SPATIAL = true
    const val OPACITY = .8f
    const val FONT = 21f
    const val LINES = 6
    const val DURATION = 7500
}

internal enum class DanmakuColor(val label: String, val argb: Long) {
    WHITE("白色",0xFFFFFFFF), BLACK("黑色",0xFF000000), RED("红色",0xFFFF5252),
    PINK("粉色",0xFFFF85B6), GOLD("金色",0xFFFFD54F), GREEN("绿色",0xFF69ED9A),
    BLUE("蓝色",0xFF70CFFF), PURPLE("紫色",0xFFC2A0FF);

    companion object {
        fun restore(name: String?, fallback: DanmakuColor) = entries.find { it.name == name } ?: fallback
    }
}

internal data class DanmakuStyle(
    val spacing: Int = 4,
    val fill: DanmakuColor = DanmakuColor.WHITE,
    val outline: DanmakuColor = DanmakuColor.PINK,
    val strokeHalfDp: Int = 1
) {
    val strokeDp get() = strokeHalfDp / 2f
    companion object {
        val spacingRange = 0..24
        val strokeRange = 0..8
        fun read(prefs: android.content.SharedPreferences): DanmakuStyle {
            val defaults = DanmakuStyle()
            return DanmakuStyle(
                prefs.getInt("danSpacing",defaults.spacing).coerceIn(spacingRange),
                DanmakuColor.restore(prefs.getString("danFill",null),defaults.fill),
                DanmakuColor.restore(prefs.getString("danOutline",null),defaults.outline),
                prefs.getInt("danStrokeHalfDp",defaults.strokeHalfDp).coerceIn(strokeRange))
        }
    }
}

internal class PlaybackOptions(private val prefs: android.content.SharedPreferences) {
    var multiLineControls by mutableStateOf(prefs.getBoolean("multiLineControls",true))
        private set
    fun changeControlStyle(multiLine: Boolean) {
        multiLineControls = multiLine
        prefs.edit().putBoolean("multiLineControls",multiLine).apply()
    }
    var convert by mutableStateOf(prefs.getBoolean("stereo",false))
    var audioMode by mutableStateOf(AudioMode.restore(
        prefs.getString("audioMode",null), prefs.getBoolean("spatialAudio",false)))
    var pauseOnInput by mutableStateOf(prefs.getBoolean("pauseOnInput",true))
    var normalSpeed by mutableFloatStateOf(prefs.getFloat("normalSpeed",1f))
    val dan = mutableStateOf(prefs.getBoolean("dan",true))
    val alpha = mutableFloatStateOf(prefs.getFloat("alpha",DanmakuDefaults.OPACITY))
    val font = mutableFloatStateOf(prefs.getFloat("size",DanmakuDefaults.FONT))
    val lines = mutableIntStateOf(prefs.getInt("rows",DanmakuDefaults.LINES))
    val volume = mutableFloatStateOf(prefs.getFloat("volume",1f))
    val muted = mutableStateOf(prefs.getBoolean("muted",false))
    private var level by mutableFloatStateOf(videoBrightness(prefs.getFloat("brightness",1f)))
    var brightness: Float
        get() = level
        set(value) { level = videoBrightness(value) }
    var holdSpeed by mutableFloatStateOf(prefs.getFloat("holdSpeed",2f))
    val tuningState = mutableStateOf(StereoTuning(
        prefs.getFloat("stereoDisparity",stereoDisparity(prefs.getFloat("depthAmount",.25f),false)),
        prefs.getFloat("stereoDepth",1f),prefs.getFloat("stereoPop",0f)))
    var tuning by tuningState
    var depthPerformance by mutableStateOf(prefs.getBoolean("depthPerformance",true))
    var flip by mutableStateOf(prefs.getBoolean("flipEyes",false))
    var edgeBlur by mutableFloatStateOf(prefs.getFloat("edgeBlur",if (prefs.getBoolean("soft",true)) .5f else 0f))
    var edgeFeather by mutableFloatStateOf(prefs.getFloat("edgeFeather",if (edgeBlur == 0f) 0f else .5f))
    var danStyle by mutableStateOf(DanmakuStyle.read(prefs))
    var spatialDan by mutableStateOf(prefs.getBoolean("spatialDan",DanmakuDefaults.SPATIAL))
    var danDuration by mutableIntStateOf(prefs.getInt("danDuration",DanmakuDefaults.DURATION))
    var tiltEnabled by mutableStateOf(prefs.getBoolean("panelTiltEnabled",false))
    var tiltDegrees by mutableIntStateOf(prefs.getInt("panelTiltDegrees",DEFAULT_PANEL_TILT).coerceIn(panelTiltRange))
    val panelTilt get() = if (tiltEnabled) tiltDegrees else 0
    var playerBarTiltDegrees by mutableIntStateOf(
        restorePlayerBarTilt(prefs.getInt("playerBarTiltDegrees",DEFAULT_PLAYER_BAR_TILT))
    )
    var autoNext by mutableStateOf(prefs.getBoolean("autoNext",false))
    private fun readPolicy(key: String, defaults: SkipPolicy): SkipPolicy {
        // Older builds wrote Auto=true even if the user never picked a mode.
        val saved = prefs.getString(key+"Mode",null)
        val mode = SkipMode.entries.find { it.name == saved }
            ?: if (prefs.getBoolean(key+"Auto",true)) defaults.mode else SkipMode.REMIND
        return SkipPolicy(prefs.getBoolean(key,defaults.enabled),mode,
            prefs.getBoolean(key+"Early",true),prefs.getInt(key+"Seconds",5).coerceIn(1,15))
    }

    var communitySources by mutableStateOf(decodeSources(prefs.getString("communitySources",null),
        upgrade = prefs.getInt("communitySourcesVersion",1) < 2))
        private set

    fun changeCommunitySources(sources: List<CommunitySource>) {
        communitySources = sources
        prefs.edit().putString("communitySources",encodeSources(sources)).putInt("communitySourcesVersion",2).apply()
    }

    var showTopLabels by mutableStateOf(prefs.getBoolean("showTopLabels",true))
        private set
    fun changeTopLabels(visible: Boolean) {
        showTopLabels = visible
        prefs.edit().putBoolean("showTopLabels", visible).apply()
    }
    var timeline by mutableStateOf(TimelineOptions(
        chapters = prefs.getBoolean("videoChapters",true),
        top = TopBarMode.restore(prefs.getString("topBar",null)),
        official = readPolicy("skipOfficial",TimelineOptions().official),
        community = readPolicy("skipCommunity",TimelineOptions().community),
        preferCommunity = prefs.getBoolean("preferCommunity",false),
        categories = TimelineOptions().categories.filterTo(mutableSetOf()) {
            prefs.getBoolean("skipCategory."+it.category,true)
        }
    ))

    private fun android.content.SharedPreferences.Editor.policy(key: String, value: SkipPolicy) =
        putBoolean(key,value.enabled).putString(key+"Mode",value.mode.name)
            .putBoolean(key+"Early",value.early).putInt(key+"Seconds",value.seconds)

    fun resetStereo() {
        tuning = StereoTuning()
        flip = false
        edgeBlur = .5f
        edgeFeather = .5f
        depthPerformance = true
    }

    fun save() {
        prefs.edit().putBoolean("stereo",convert).putBoolean("pauseOnInput",pauseOnInput)
            .putBoolean("videoChapters",timeline.chapters).putString("topBar",timeline.top.name)
            .policy("skipOfficial",timeline.official).policy("skipCommunity",timeline.community)
            .putBoolean("preferCommunity",timeline.preferCommunity)
            .apply {
                TimelineOptions().categories.forEach { putBoolean("skipCategory."+it.category,it in timeline.categories) }
            }
            .putString("audioMode",audioMode.name).remove("spatialAudio")
            .putFloat("normalSpeed",normalSpeed).putBoolean("dan",dan.value).putFloat("alpha",alpha.floatValue)
            .putFloat("size",font.floatValue).putInt("rows",lines.intValue)
            .putFloat("volume",volume.floatValue).putBoolean("muted",muted.value)
            .putFloat("brightness",brightness).putFloat("holdSpeed",holdSpeed)
            .putFloat("stereoDisparity",tuning.disparity).putFloat("stereoDepth",tuning.depth)
            .putFloat("stereoPop",tuning.pop).putBoolean("flipEyes",flip).putFloat("edgeBlur",edgeBlur)
            .putFloat("edgeFeather",edgeFeather)
            .putBoolean("depthPerformance",depthPerformance)
            .putBoolean("panelTiltEnabled",tiltEnabled).putInt("panelTiltDegrees",tiltDegrees)
            .putInt("playerBarTiltDegrees",playerBarTiltDegrees)
            .putInt("danSpacing",danStyle.spacing).putInt("danStrokeHalfDp",danStyle.strokeHalfDp)
            .putString("danFill",danStyle.fill.name).putString("danOutline",danStyle.outline.name)
            .putBoolean("spatialDan",spatialDan).putInt("danDuration",danDuration).putBoolean("autoNext",autoNext).apply()
    }
}

// One pointer sequence owns exactly one action through release or cancellation.
internal enum class VideoGesture {
    PENDING, ACCELERATE, SEEK, LEVEL, IGNORED;

    fun hold() = if (this == PENDING) ACCELERATE else this
    fun move(dx: Float, dy: Float, slop: Float, allowLevel: Boolean = false): VideoGesture = when {
        // Allow one slop of pinch drift on both axes before committing to a drag.
        this != PENDING || dx*dx + dy*dy <= 2f*slop*slop -> this
        abs(dx) >= abs(dy) -> SEEK
        allowLevel -> LEVEL
        // A disabled vertical drag must not turn into a tap, a hold or a seek.
        else -> IGNORED
    }
}

internal fun seekTarget(start: Long, fraction: Float, duration: Long): Long =
    (start + fraction.coerceIn(-1f,1f).times(minOf(duration,180000L)).toLong()).coerceIn(0,duration.coerceAtLeast(0))

// Ignore small vertical pinch drift before changing a persistent brightness setting.
internal fun dragBrightness(start: Float, dy: Float, height: Int, slop: Float): Float? {
    if (height <= 0 || !dy.isFinite()) return null
    val deadZone = maxOf(2f * slop, height * .03f)
    val travel = abs(dy) - deadZone
    if (travel <= 0f) return null
    return videoBrightness(start - sign(dy) * travel / height * 1.5f)
}

// A hover pointer from an Augment can accompany the new press on the video.
internal fun canvasDown(changes: List<PointerInputChange>): PointerInputChange? =
    changes.singleOrNull { it.pressed }?.takeUnless { it.previousPressed || it.isConsumed }

internal fun hoverOnly(changes: List<PointerInputChange>) =
    changes.none { it.pressed || it.previousPressed }

private suspend fun AwaitPointerEventScope.awaitCanvasDown(): PointerInputChange {
    while (true) {
        // Respect child controls that already consumed this press.
        val event = awaitPointerEvent(PointerEventPass.Main)
        val down = canvasDown(event.changes) ?: continue
        if (down.type != PointerType.Mouse || !event.buttons.isSecondaryPressed) return down
    }
}

internal fun isDoubleTap(elapsedMs: Long, distance: Float, slop: Float) =
    elapsedMs in 30L..380L && distance < slop * 6

internal fun previewIndex(points: org.json.JSONArray, ms: Long): Int {
    val first = if (points.length() > 1 && points.optLong(1) == 0L) 1 else 0
    var lo = first
    var hi = points.length()
    while (lo + 1 < hi) {
        val mid = (lo + hi) / 2
        if (points.optLong(mid) * 1000L <= ms) lo = mid else hi = mid
    }
    return lo - first
}

private class Shots(private val info: JSONObject) {
    private val times = info.optJSONArray("index")
    private val urls = info.optJSONArray("image")
    private val columns = info.optInt("img_x_len",10).coerceIn(1,100)
    private val rows = info.optInt("img_y_len",10).coerceIn(1,100)
    private var cached = -1
    private var page: Bitmap? = null
    @Synchronized fun frame(ms: Long): Bitmap? {
        val points = times ?: return null
        if (points.length() == 0) return null
        val idx = previewIndex(points,ms)
        val sheet = idx/(columns*rows)
        if (sheet != cached) {
            val url = urls?.optString(sheet)?.secureUrl()?.takeIf { it.startsWith("https://") } ?: return null
            val request = Request.Builder().url(url).header("Referer","https://www.bilibili.com/").build()
            page = Bili.client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                BitmapFactory.decodeStream(response.body?.byteStream()) ?: return null
            }
            cached = sheet
        }
        val img = page ?: return null
        val width = img.width / columns
        val height = img.height / rows
        return Bitmap.createBitmap(img,(idx%columns)*width,(idx/columns%rows)*height,width,height)
    }
}

internal class BulletLinks {
    var canvas: LayoutCoordinates? = null
    val labels = mutableMapOf<Any, Pair<LayoutCoordinates, Long>>()

    fun hit(point: androidx.compose.ui.geometry.Offset, padding: Float): Long? {
        val root = canvas?.takeIf { it.isAttached } ?: return null
        var closest = Float.POSITIVE_INFINITY
        var result: Long? = null
        for ((label, millis) in labels.values) {
            if (!label.isAttached) continue
            val rect = root.localBoundingBoxOf(label, clipBounds = false)
            if (rect.right <= 0 || rect.left >= root.size.width || rect.isEmpty) continue
            val distance = bulletHitDistance(rect, point, padding)
            if (distance < closest) {
                closest = distance
                result = millis
            }
        }
        return result
    }
}

internal fun bulletHitDistance(rect: androidx.compose.ui.geometry.Rect, point: androidx.compose.ui.geometry.Offset,
                               padding: Float): Float {
    val dx = maxOf(rect.left - point.x, point.x - rect.right, 0f)
    val dy = maxOf(rect.top - point.y, point.y - rect.bottom, 0f)
    return if (dx <= padding && dy <= padding) dx * dx + dy * dy else Float.POSITIVE_INFINITY
}

@Composable
internal fun PlaybackGestures(p: Playback,clip: Clip,options: PlaybackOptions,locked: Boolean,
                              chapters: List<VideoMark>,focusControls: FocusControls?,geometry: ScreenGeometry,
                              bullets: @Composable (BulletLinks?) -> Unit,content: @Composable () -> Unit) {
    if (p.format.vr) {
        Box(Modifier.fillMaxSize(),contentAlignment = Alignment.Center) {
            content()
            if (!p.immersive) {
                val hitSurface = if (locked) Modifier else Modifier.spatialHoverEffect { _ -> alpha(1f) }
                Box(Modifier.matchParentSize().zOffset { 10.dp.toPx() }.then(hitSurface)
                    .background(Color.Black.copy((1f-options.brightness).coerceAtLeast(.005f))))
            }
            bullets(null)
        }
        return
    }
    val account = LocalAccount.current
    var feedback by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<Long?>(null) }
    var holding by remember { mutableStateOf(false) }
    var shots by remember(clip.cid) { mutableStateOf<Shots?>(null) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(preview != null) { if (preview != null) android.util.Log.i("CinePerch","Seek preview frame ready") }
    LaunchedEffect(clip.cid) {
        if (clip.live || clip.cid <= 0 || clip.bvid.isBlank()) return@LaunchedEffect
        try {
            val data = account.read("/x/player/videoshot?bvid=${clip.bvid}&cid=${clip.cid}&index=1")
            if ((data.optJSONArray("image")?.length() ?: 0) > 0) shots = Shots(data)
        } catch (e: Exception) { e.readable() }
    }
    LaunchedEffect(shots) {
        preview = null
        val source = shots ?: return@LaunchedEffect
        snapshotFlow { target?.div(500L) }.distinctUntilChanged().conflate().collect { tick ->
            try {
                val frame = if (tick == null) null else withContext(Dispatchers.IO) { source.frame(tick*500) }
                preview = frame.takeIf { target != null }
            } catch (e: Exception) { e.readable(); preview = null }
        }
    }
    LaunchedEffect(feedback,holding,target != null) {
        if (feedback.isNotEmpty() && !holding && target == null) { delay(950); feedback = "" }
    }
    fun adjust(left: Boolean, value: Float) {
        if (left) {
            options.brightness = value
            feedback = "亮度  ${(options.brightness*100).roundToInt()}%"
        } else {
            p.adjustVolume(value)
            feedback = "音量  ${(p.volume*100).toInt()}%"
        }
    }
    val links = remember(p) { BulletLinks() }
    val vertical = CinemaSettings.verticalGestures
    // Keep the recognizer above both hit targets. PICO can dispatch directly to SpatialView.
    Box(Modifier.fillMaxSize()
        .onGloballyPositioned { links.canvas = it }
        .semantics {
            contentDescription = "视频画面"
            role = Role.Button
            if (!locked && focusControls != null) onClick("显示播放控制") { focusControls.reveal(); true }
            else if (!locked) onClick("播放或暂停") { p.toggle(); true }
        }
        .pointerInput(p,locked,vertical) {
            if (locked || !vertical.enabled) return@pointerInput
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type == PointerEventType.Scroll) event.changes.forEach { change ->
                        val left = change.position.x < size.width/2
                        val scroll = change.scrollDelta
                        if (change.isConsumed || !vertical.allowsScroll(left,scroll.x,scroll.y)) return@forEach
                        adjust(left,(if (left) options.brightness else p.volume)-scroll.y.coerceIn(-1f,1f)*.05f)
                        change.consume()
                    }
                }
            }
        }
        .pointerInput(p,locked,focusControls,vertical) {
            if (locked) return@pointerInput
            var lastTap = -1000L
            var lastPoint = androidx.compose.ui.geometry.Offset.Zero
            awaitEachGesture {
                val down = awaitCanvasDown()
                // Capture before the label scrolls away. A drag or hold still takes precedence.
                val link = if (focusControls?.visible == false) null else links.hit(down.position, 6.dp.toPx())
                down.consume()
                val slop = maxOf(viewConfiguration.touchSlop,10.dp.toPx())
                android.util.Log.d("CinePerch","Video press input=${down.type}")
                val old = p.speed
                val initial = p.position
                val left = down.position.x < size.width/2
                val allowLevel = vertical.allows(left)
                val base = if (left) options.brightness else p.volume
                var gesture = VideoGesture.PENDING
                val press = scope.launch {
                    delay(460)
                    if (gesture == VideoGesture.PENDING && p.live) {
                        feedback = "直播暂不支持快进"
                    } else if (gesture == VideoGesture.PENDING && (p.playing || p.playRequested)) {
                        // A drag or release cancels this wait even during buffering.
                        snapshotFlow { p.playing }.first { it }
                        if (gesture != VideoGesture.PENDING || p.locked) return@launch
                        gesture = gesture.hold()
                        lastTap = -1000L
                        holding = true
                        p.changeSpeed(maxOf(old,options.holdSpeed))
                        feedback = "快进  ${p.speed}×"
                        android.util.Log.i("CinePerch","Gesture hold ${p.speed}")
                    }
                }
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (hoverOnly(event.changes)) continue
                        val step = event.changes.firstOrNull { it.id == down.id && (it.pressed || it.previousPressed) } ?: break
                        if (event.changes.any { it.id != down.id && it.pressed }) {
                            android.util.Log.d("CinePerch","Video gesture cancelled: multiple pointers")
                            break
                        }
                        val delta = step.position - down.position
                        // A short pinch can report its first significant movement on release.
                        val moved = gesture.move(delta.x,delta.y,slop,allowLevel)
                        if (moved != gesture) {
                            lastTap = -1000L
                            press.cancel()
                            gesture = moved
                        }
                        if (!step.pressed) {
                            if (gesture == VideoGesture.SEEK && target != null) {
                                p.seek(requireNotNull(target),origin = initial,gestureMs = step.uptimeMillis - down.uptimeMillis)
                                android.util.Log.i("CinePerch","Gesture seek committed")
                            } else if (gesture == VideoGesture.LEVEL) {
                                android.util.Log.i("CinePerch",if (left) "Gesture brightness ${options.brightness}" else "Gesture volume ${p.volume}")
                            } else if (gesture == VideoGesture.PENDING && step.uptimeMillis - down.uptimeMillis < 460) {
                                if (link != null && link <= p.duration && delta.getDistance() <= slop) {
                                    lastTap = -1000L
                                    android.util.Log.i("CinePerch","Bullet time seek")
                                    p.seek(link,origin = initial,gestureMs = step.uptimeMillis - down.uptimeMillis)
                                } else if (isDoubleTap(step.uptimeMillis-lastTap,
                                        (step.position-lastPoint).getDistance(),slop)) {
                                    feedback = if (p.playing) "暂停" else "播放"
                                    p.toggle()
                                    lastTap = -1000L
                                    android.util.Log.i("CinePerch","Gesture double tap")
                                } else {
                                    focusControls?.reveal()
                                    lastTap = step.uptimeMillis
                                    lastPoint = step.position
                                }
                            }
                            step.consume()
                            break
                        }
                        if (gesture == VideoGesture.SEEK && p.live) feedback = "直播暂不支持拖动进度"
                        else if (gesture == VideoGesture.SEEK && p.duration > 0) {
                            target = seekTarget(initial,delta.x/size.width,p.duration)
                            p.previewMs = target
                            feedback = timeLabel((target ?: 0)/1000)+" / "+timeLabel(p.duration/1000)
                        } else if (gesture == VideoGesture.LEVEL) {
                            if (left) {
                                val next = dragBrightness(base,delta.y,size.height,slop)
                                if (next != null || base != options.brightness) adjust(true,next ?: base)
                            } else adjust(false,base-delta.y/size.height*1.5f)
                        }
                        step.consume()
                    }
                } finally {
                    press.cancel()
                    if (holding) {
                        p.restoreHoldSpeed(old)
                        android.util.Log.i("CinePerch","Gesture hold released speed=${p.speed}")
                        holding = false
                        feedback = ""
                    }
                    if (target != null) p.previewMs = null
                    target = null
                }
            }
        },contentAlignment = Alignment.Center) {
        content()
        // Only older runtimes without a working mesh material need the planar fallback.
        if (p.dimmerFallback) {
            val dim = panelOpacity(options.brightness,p.stereo)
            if (dim > 0f) Box(Modifier.matchParentSize().zOffset { geometry.inFront(8f).dp.toPx() }
                .background(Color.Black.copy(dim)))
        }
        // Keep the canvas gaze target behind all bullet planes.
        if (!locked) Spacer(Modifier.matchParentSize().zOffset { geometry.inFront(10f).dp.toPx() }
            .spatialHoverEffect { _ -> alpha(1f) })
        bullets(links)
        val previewTime = p.previewMs
        val previewChapter = previewTime?.let { chapters.chapterAt(it) }
        if (feedback.isNotEmpty() || previewChapter != null) {
            Column(Modifier.zOffset { geometry.inFront(18f).dp.toPx() }.background(Color.Black.copy(.75f),RoundedCornerShape(17.dp))
                .padding(14.dp,9.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                if (target != null) preview?.let { Image(it.asImageBitmap(),"进度预览",Modifier.size(170.dp,96.dp)) }
                previewChapter?.let {
                    Text(it.title,color = Color.White,fontSize = 16.sp,maxLines = 2)
                }
                Text(if (previewTime != null) timeLabel(previewTime/1000)+" / "+timeLabel(p.duration/1000) else feedback,
                    color = Color.White,fontSize = 17.sp)
            }
        }
    }
}

// Eye-hand rays can send hover-only packets between updates from the pinching hand.
// Only the active hand's release ends a drag. Never project its release coordinates.
internal fun panoramaPointer(changes: List<PointerInputChange>, active: PointerId?): PointerInputChange? =
    if (active == null) changes.firstOrNull { it.pressed && !it.previousPressed }
    else changes.firstOrNull { it.id == active && (it.pressed || it.previousPressed) }

@Composable
internal fun Modifier.panoramaInput(p: Playback, locked: Boolean, focusControls: FocusControls?): Modifier {
    if (!p.format.vr || p.immersive || locked) return this
    val context = LocalContext.current
    var spatialDrag by remember(p) { mutableStateOf(false) }
    return this
        .pointerInput(p,context) {
            detectSpatialDragGesture(context) { event ->
                val delta = event.dragAmount
                if (delta.x.isFinite() && delta.y.isFinite() && (delta.x != 0f || delta.y != 0f)) {
                    spatialDrag = true
                    p.look(p.angle.drag(p.format.projection,delta.x/size.width,delta.y/size.height))
                }
            }
        }
        .semantics {
            contentDescription = "视频画面"
            role = Role.Button
            if (focusControls != null) onClick("显示播放控制") { focusControls.reveal(); true }
            else onClick("播放或暂停") { p.toggle(); true }
        }
        .pointerInput(p,focusControls) {
            val slop = viewConfiguration.touchSlop
            var lastTap = -1000L
            var lastPoint = androidx.compose.ui.geometry.Offset.Zero
            awaitPointerEventScope {
                var down: PointerInputChange? = null
                var start = p.angle
                var dragging = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    // Reacquire a new pinch after a system cancellation without a matching up.
                    if (event.type == PointerEventType.Press && event.changes.none {
                            it.id == down?.id && it.previousPressed && it.pressed
                        }) {
                        down = null
                    }
                    val first = down
                    if (first == null && event.type == PointerEventType.Scroll) {
                        event.changes.forEach { step ->
                            val scroll = step.scrollDelta
                            p.look(p.angle.drag(p.format.projection,-scroll.x*.05f,-scroll.y*.05f))
                            step.consume()
                        }
                        continue
                    }
                    val step = panoramaPointer(event.changes,first?.id) ?: continue
                    if (first == null) {
                        if (step.type == PointerType.Mouse && event.buttons.isSecondaryPressed) continue
                        spatialDrag = false
                        down = step
                        start = p.angle
                        dragging = false
                    } else if (step.pressed) {
                        val delta = step.position - first.position
                        if (!spatialDrag && delta.isFinite && (dragging || delta.getDistance() > slop)) {
                            dragging = true
                            lastTap = -1000L
                            p.look(start.drag(p.format.projection,delta.x/size.width,delta.y/size.height))
                        }
                    } else {
                        if (dragging || spatialDrag) {
                            lastTap = -1000L
                        } else if (step.uptimeMillis-first.uptimeMillis < 460) {
                            if (isDoubleTap(step.uptimeMillis-lastTap,(first.position-lastPoint).getDistance(),slop)) {
                                p.toggle()
                                lastTap = -1000L
                            } else {
                                focusControls?.reveal()
                                lastTap = step.uptimeMillis
                                lastPoint = first.position
                            }
                        }
                        down = null
                    }
                    if (dragging) step.consume()
                }
            }
        }
}
