package ink.tooru.bicobico.content

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalSpatialContainerStateManager
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import com.pico.spatial.ui.platform.ProvidePhysicalLengthConverter
import com.pico.spatial.ui.platform.ScaledType
import ink.tooru.bicobico.player.FocusPlayer
import ink.tooru.bicobico.player.ScreenLayout
import ink.tooru.bicobico.player.ScreenGeometry
import ink.tooru.bicobico.player.spatialScale
import kotlin.math.abs
import kotlin.math.roundToInt
import ink.tooru.bicobico.platform.SystemCinema
import kotlinx.coroutines.delay

internal data class VerticalGestures(val brightness: Boolean = false, val volume: Boolean = false) {
    val enabled get() = brightness || volume
    fun allows(left: Boolean) = if (left) brightness else volume
    fun allowsScroll(left: Boolean, dx: Float, dy: Float) = allows(left) && dy.isFinite() && abs(dy) > abs(dx)

    fun save(prefs: SharedPreferences) {
        prefs.edit().putBoolean("brightnessGesture",brightness).putBoolean("volumeGesture",volume).apply()
    }

    companion object {
        fun read(prefs: SharedPreferences) = VerticalGestures(
            brightness = prefs.getBoolean("brightnessGesture",false),
            volume = prefs.getBoolean("volumeGesture",false)
        )
    }
}

// Headset-level options are shared by Home and the currently open player.
internal object CinemaSettings {
    private lateinit var prefs: SharedPreferences
    var screen by mutableStateOf(ScreenLayout.FLAT)
        private set
    var player by mutableStateOf(FocusPlayer.INTERNAL)
        private set
    var assistant by mutableStateOf(false)
        private set
    var faceViewer by mutableStateOf(false)
        private set
    var autoClosePlayer by mutableStateOf(true)
        private set
    var verticalGestures by mutableStateOf(VerticalGestures())
        private set

    fun load(context: Context) = load(context.getSharedPreferences("cinema_settings",Context.MODE_PRIVATE))

    fun load(storage: SharedPreferences) {
        prefs = storage
        screen = ScreenLayout.entries.find { it.name == prefs.getString("screen",null) } ?: ScreenLayout.FLAT
        player = FocusPlayer.entries.find { it.name == prefs.getString("focus",null) } ?: FocusPlayer.INTERNAL
        assistant = prefs.getBoolean("assistant",false)
        faceViewer = prefs.getBoolean("face_viewer",false)
        autoClosePlayer = prefs.getBoolean("autoClosePlayer",true)
        verticalGestures = VerticalGestures.read(prefs)
    }

    fun selectAutoClosePlayer(value: Boolean) {
        autoClosePlayer = value
        prefs.edit().putBoolean("autoClosePlayer",value).apply()
    }

    fun selectVerticalGestures(value: VerticalGestures) {
        verticalGestures = value
        value.save(prefs)
    }

    fun selectScreen(value: ScreenLayout) {
        screen = value
        prefs.edit().putString("screen",value.name).apply()
    }

    fun selectPlayer(value: FocusPlayer) {
        player = value
        prefs.edit().putString("focus",value.name).apply()
    }

    fun allowAssistant(value: Boolean) {
        assistant = value
        prefs.edit().putBoolean("assistant",value).apply()
    }

    fun selectFacing(value: Boolean) {
        faceViewer = value
        prefs.edit().putBoolean("face_viewer",value).apply()
    }
}

@Composable
internal fun AutoClosePlayerSetting() {
    Setting("播完自动关闭播放窗口",CinemaSettings.autoClosePlayer,
        hint = "开启连播时，播完最后一条再关闭。直播不受影响。",
        change = CinemaSettings::selectAutoClosePlayer)
}

@Composable
internal fun VerticalGestureSettings() {
    val settings = CinemaSettings
    Setting("左侧滑动调亮度",settings.verticalGestures.brightness) {
        settings.selectVerticalGestures(settings.verticalGestures.copy(brightness = it))
    }
    Setting("右侧滑动调音量",settings.verticalGestures.volume) {
        settings.selectVerticalGestures(settings.verticalGestures.copy(volume = it))
    }
    SettingHint("仅影响视频画面上的上下滑动和滚动。关闭后仍可使用播放器滑杆。")
}

// The view can acquire its final physical scale after composition without a new
// dp measurement. Read both converters together so the ratio is from one instant.
@Composable
internal fun windowDistanceScale(enabled: Boolean): Float {
    if (!enabled) return 1f
    var scale by remember { mutableFloatStateOf(1f) }
    val onstage = LocalSpatialContainerStateManager.current.isOnstage.value
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    ProvidePhysicalLengthConverter(ScaledType.Scaled) {
        val scaled = LocalPhysicalLengthConverter.current
        ProvidePhysicalLengthConverter(ScaledType.Unscaled) {
            val unscaled = LocalPhysicalLengthConverter.current
            fun sample() {
                val reference = scaled.dpToLength(1000.dp,LengthUnit.Meters)
                val physical = unscaled.dpToLength(1000.dp,LengthUnit.Meters)
                if (physical > 0 && reference > 0) {
                    val value = spatialScale(physical,reference)
                    if (kotlin.math.abs(value-scale) >= .001f) scale = value
                }
            }
            SideEffect { sample() }
            if (onstage) LaunchedEffect(lifecycle,scaled,unscaled) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    // Catch delayed placement and surface restoration. The slow
                    // check covers a missed push event, with no frame callbacks.
                    repeat(8) { sample(); delay(180) }
                    while (true) { sample(); delay(900) }
                }
            }
        }
    }
    return scale
}

@Composable
internal fun CinemaOptions(geometry: ScreenGeometry? = null, focused: Boolean = false) {
    val context = LocalContext.current
    val settings = CinemaSettings
    val system = remember(context,settings.player) { SystemCinema.available(context) }
    val screen = settings.screen
    DropdownSetting("大屏布局",screen,ScreenLayout.entries,{ it.label },settings::selectScreen)
    val note = when (screen) {
        ScreenLayout.FLAT -> "保持平面。可在「其他设置」手动调整侧面板角度。"
        ScreenLayout.CYLINDER -> when {
            geometry == null -> "放大或推远窗口，银幕逐渐弯曲，简介和评论跟随两端环绕。"
            geometry.planarOnly -> "当前片源或渲染模式使用平面，切回普通视频后自动恢复。"
            geometry.arc == 0 -> "小窗保持平面，放大或推远时银幕和两侧面板一起环绕。"
            focused -> "银幕弯曲 ${geometry.arc}°，退出聚焦后两侧面板随曲面展开。"
            else -> "银幕弯曲 ${geometry.arc}°，两侧各内转 ${geometry.side.angle.roundToInt()}°。随大小和距离调整。"
        }
        ScreenLayout.WINGS -> when {
            focused -> "聚焦时隐藏侧栏，退出聚焦后恢复环抱布局。"
            geometry == null -> "中央画面保持平直，放大或推远时简介和评论向内转动。"
            else -> "中央画面保持平直，两侧各内转 ${geometry.side.angle.roundToInt()}°。"
        }
    }
    SettingHint(note)
    Setting("正对我（躺看）",settings.faceViewer,
        hint = "新开窗口时生效。把窗口上下拖到视线中央，PICO 会随高度调整朝向。",change = settings::selectFacing)
    DropdownSetting("聚焦播放器",settings.player,FocusPlayer.entries,{ it.label },settings::selectPlayer)
    if (settings.player == FocusPlayer.SYSTEM) SettingHint(when {
        !system -> "当前未找到 PICO 系统播放器，将使用 CinePerch。"
        else -> "下次聚焦时用系统播放器打开兼容点播，画质和进度可能不同步。直播、全景或不支持的片源留在应用内。"
    })
    if (geometry == null) {
        val supported = remember(context) {
            Build.VERSION.SDK_INT >= 36 && runCatching {
                context.getSystemService(Context.APP_FUNCTION_SERVICE) != null
            }.getOrDefault(false)
        }
        Setting("豆包语音控制",settings.assistant,available = supported,hint = when {
            !supported -> "此系统暂不支持 AppFunctions，仍可使用手势操作。"
            settings.assistant -> "可试试「快进 30 秒」「放大 20%」「播放搜索结果第三个」。语音识别和指令分发由系统负责。"
            else -> "允许系统助手搜索、选片、打开 UP 主空间和控制播放。CinePerch 不录音，需要系统助手支持。"
        },change = settings::allowAssistant)
    }
}
