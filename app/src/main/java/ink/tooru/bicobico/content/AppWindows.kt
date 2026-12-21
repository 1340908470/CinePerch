package ink.tooru.bicobico.content

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.LocalSpatialContainerStateManager
import com.pico.spatial.ui.design.windows.SubwindowPlacement
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import android.app.ActivityManager
import android.util.Log
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import android.content.Context
import android.os.Bundle
import ink.tooru.bicobico.R
import ink.tooru.bicobico.platform.LaunchActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import com.pico.spatial.ui.design.menu.Menu
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import com.pico.spatial.ui.design.menu.rememberMenuPositionProvider
import kotlin.math.roundToInt
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.*
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import com.pico.spatial.ui.platform.resize.ContainerResizeRestriction
import com.pico.spatial.ui.platform.containers.WindowContainerScope
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.PictureRatio
import ink.tooru.bicobico.player.PictureFit
import ink.tooru.bicobico.player.PlayerSize

internal const val DEFAULT_PANEL_TILT = 10
internal val panelTiltRange = 1..25
internal const val DEFAULT_PLAYER_BAR_TILT = -6
internal val playerBarTiltRange = -12..0

// Each panel turns about the edge next to the video, keeping the gap constant.
internal fun panelRotation(side: SubwindowPlacement, angle: Float): Rotation3D {
    val left = side == SubwindowPlacement.Left
    return Rotation3D(angle,if (left) RotationAxis3D.Y else -RotationAxis3D.Y,
        if (left) NormalizedPoint3D.Right else NormalizedPoint3D.Left)
}

internal fun Modifier.windowMaterial() = backgroundMaterial(enable = true, style = Material.Thick)

@Composable
internal fun PlayerSideWindow(side: SubwindowPlacement, tilt: Int, sideHeight: Int, content: @Composable () -> Unit) {
    val angle by animateFloatAsState(tilt.toFloat(),tween(180),label = "侧面板倾斜")
    val leftSide = side == SubwindowPlacement.Left
    val popups = remember { mutableStateListOf<PlayerPopupAnchor>() }
    Augment(
        anchor = if (leftSide) NormalizedPoint3D.TopLeftFront else NormalizedPoint3D.TopRightFront,
        alignment = if (leftSide) AugmentContentAlignment.TopRight else AugmentContentAlignment.TopLeft,
        offset = DpOffset3D(if (leftSide) (-24).dp else 24.dp,0.dp,0.dp),
        rotation3D = panelRotation(side,angle), cornerRadius = 24.dp, enableMaterialBackground = true
    ) {
        var bounds by remember { mutableStateOf<IntRange?>(null) }
        Box(Modifier.size(360.dp,sideHeight.dp).clip(RoundedCornerShape(24.dp))
            .windowMaterial().onGloballyPositioned {
            val left = it.positionInWindow().x.roundToInt()
            bounds = left until left + it.size.width
        }) {
            CompositionLocalProvider(LocalTiltedPanel provides bounds, LocalPlayerPopups provides popups) {
                content()
            }
        }
    }
    // A flat sibling must clear even the edge of the panel closest to the viewer.
    val radians = Math.toRadians(angle.toDouble())
    val depth = (360 * sin(radians)).toFloat()
    val panelWidth = (360 * cos(radians)).toFloat()
    val distance = (24 + panelWidth / 2 - depth / 3).dp
    popups.forEach { popup ->
        val x = popup.center ?: return@forEach
        key(popup) {
            val centerY = popup.top + popup.height / 2
            val above = centerY > sideHeight.dp / 2
            // The flat surface is nearer than an inner-edge trigger. Compensate
            // its vertical parallax, especially for the first and last rows.
            val outward = if (leftSide) -x.value else x.value
            val triggerDepth = depth * (0.5f + outward / 360f).coerceIn(0f,1f)
            val parallax = (depth + 12f - triggerDepth) / (1200f - triggerDepth)
            val anchorY = centerY + (sideHeight.dp / 2 - centerY) * parallax
            Augment(anchor = if (leftSide) NormalizedPoint3D.TopLeftFront else NormalizedPoint3D.TopRightFront,
                alignment = AugmentContentAlignment.TopCenter,
                offset = DpOffset3D(if (leftSide) -distance else distance,anchorY,(depth + 12).dp),
                enableMaterialBackground = false) {
                val density = LocalDensity.current
                val provider = remember(x,popup.height,panelWidth,above,density) {
                    val halfWidth = with(density) { (panelWidth / 2 - 30).dp.roundToPx() }
                    val gap = with(density) { (popup.height / 2 + 8.dp).roundToPx() }
                    val desired = with(density) { x.roundToPx() }
                    object : PopupPositionProvider {
                        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                            layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                            val half = popupContentSize.width / 2
                            val room = (halfWidth - half).coerceAtLeast(0)
                            val left = anchorBounds.center.x + desired.coerceIn(-room,room) - half
                            val y = if (above) anchorBounds.top - gap - popupContentSize.height
                                else anchorBounds.bottom + gap
                            return IntOffset(left,y)
                        }
                    }
                }
                Box(Modifier.size(1.dp)) {
                    CompositionLocalProvider(LocalPlayerMenuPosition provides provider) { popup.content.value() }
                }
            }
        }
    }
}

internal val LocalTiltedPanel = compositionLocalOf<IntRange?> { null }
internal val LocalPlayerMenuPosition = compositionLocalOf<PopupPositionProvider?> { null }

@Composable
internal fun panelMenuPosition(): PopupPositionProvider =
    LocalPlayerMenuPosition.current ?: rememberMenuPositionProvider()

@Composable
internal fun PanelMenu(onDismissRequest: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    PlayerPopup {
        Menu(positionProvider = panelMenuPosition(),onDismissRequest = onDismissRequest,content = content)
    }
}

internal class VideoFraming {
    var ratio by mutableStateOf(PictureRatio.AUTO)
    var fit by mutableStateOf(PictureFit.FIT)
}

/** These choices belong to the open player window, not to an individual clip. */
internal class PlayerPanels {
    var locked by mutableStateOf(false)
    var focusHeight by mutableStateOf<Int?>(null)
    val focused get() = focusHeight != null
    var focusSettings by mutableStateOf(false)
    fun toggleFocus(height: Int, aspect: Float) {
        focusSettings = false
        focusHeight = if (focused) null else PlayerSize.fit(height * 3 / 2,aspect).height
    }

    var settingsOpen by mutableStateOf(false)
    var settingsTab by mutableIntStateOf(0)
    var left by mutableStateOf("简介")
    var right by mutableIntStateOf(2)
    var descending by mutableStateOf(false)
    var newest by mutableStateOf(false)

    fun enterFeed() {
        left = "简介"
        right = 0
        locked = false
        settingsOpen = false
    }

    fun leftTab(hasParts: Boolean) = when {
        left == "选集" && !hasParts -> "简介"
        else -> left
    }
    fun rightTab(live: Boolean, hasPlaylist: Boolean, inFeed: Boolean = false) = when {
        live -> 1
        right == 3 && !inFeed -> if (hasPlaylist) 0 else 2
        right == 0 && !hasPlaylist -> 2
        else -> right
    }
}

// Each tag click is a new request, even when the previous search had the same text.
internal class SearchRequest(val term: String = "")

internal class HomeNavigation {
    var homeWindow: HomeWindow? = null
    var search by mutableStateOf<SearchRequest?>(null)
    var playingClip by mutableStateOf<Clip?>(null)
    var homeMaskDismissed by mutableStateOf(false)
    var homeHidden by mutableStateOf(false)
    var restoreHomeContainer: (() -> Boolean)? = null
    private var homeRestarted = false

    fun markHomeStarted() {
        homeRestarted = false
    }

    fun restoreOrLaunch(context: Context): Boolean {
        val home = homeWindow
        if (home?.restore() == true) return true
        if (restoreHomeContainer?.invoke() == true) return true
        if (home != null && !home.hiddenByPlayerNow) return false
        if (homeRestarted) return true
        homeRestarted = true
        val task = context.getSystemService(ActivityManager::class.java)?.appTasks?.firstOrNull {
            it.taskInfo.baseActivity?.className == LaunchActivity::class.java.name
        }
        if (task != null) {
            Log.i("BiCoBiCo","Bringing Home task to front task=${task.taskInfo.taskId}")
            task.moveToFront()
            return true
        }
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return false
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
            android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
            android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        Log.i("BiCoBiCo","Launching Home activity")
        context.startActivity(intent)
        return true
    }

    fun searchTag(context: Context, tag: String) {
        val term = tagKeyword(tag)
        if (term.isEmpty()) return
        search = SearchRequest(term)
        if (homeWindow?.restore() == true) return
        val home = context.getSystemService(ActivityManager::class.java)?.appTasks?.firstOrNull {
            it.taskInfo.baseActivity?.className == LaunchActivity::class.java.name
        }
        if (home != null) home.moveToFront()
        else context.packageManager.getLaunchIntentForPackage(context.packageName)?.let(context::startActivity)
    }
}
// Only restore a window that this player actually minimized.
internal class HomeWindow(private val minimize: () -> Boolean, private val show: () -> Boolean,
                          val minimizeContainer: () -> Boolean = { false }, val restoreContainer: () -> Boolean = { false }) {
    private var hiddenByPlayer = false
    val hiddenByPlayerNow get() = hiddenByPlayer
    fun hide() {
        if (!hiddenByPlayer) hiddenByPlayer = minimize()
    }
    fun restore(): Boolean {
        if (!hiddenByPlayer) return false
        if (!show()) return false
        hiddenByPlayer = false
        return true
    }
}

internal const val PLAYER_WINDOW = "Player"
internal const val CREATOR_WINDOW = "Creator"
private const val CREATOR_MID = "profileMid"

internal fun creatorWindowTag(mid: Long): String {
    require(mid > 0)
    return "profile-$mid"
}

private fun SpatialNavigator.openCreator(mid: Long) {
    if (mid <= 0) return
    openWindowContainer(CREATOR_WINDOW,tag = creatorWindowTag(mid),
        bundle = Bundle().apply { putLong(CREATOR_MID,mid) })
}

internal class AppWindows {
    private val navigation = HomeNavigation()
    private var watching by mutableStateOf<Clip?>(null)
    private var browsing by mutableStateOf<WatchFeed?>(null)

    private val opener = SingleOpener()
    private var singlePreview by mutableStateOf<VideoPreview?>(null)

    private fun openSingle(scope: kotlinx.coroutines.CoroutineScope, account: Account, clip: Clip, show: () -> Unit = {}) {
        val revision = account.revision
        opener.open(scope,clip) { preview ->
            if (account.revision != revision) return@open
            viewer = account.user?.id ?: 0
            browsing = null
            singlePreview = preview
            watching = clip
            show()
        }
    }
    private var viewer by mutableLongStateOf(0L)
    private var historyVersion by mutableIntStateOf(0)
    private var shared by mutableStateOf<Account?>(null)

    @Composable
    fun WindowContainerScope.Home() {
        PicoTheme {
            WindowName(LocalContext.current.getString(R.string.app_name))
            val navigator = LocalSpatialNavigator.current
            val openScope = rememberCoroutineScope()
            val activity = LocalView.current.context.hostActivity() as? LaunchActivity
                ?: LocalContext.current.hostActivity() as? LaunchActivity
            DisposableEffect(activity) {
                // Finishing Player can make the app ineligible for background activity starts.
                // Keep Home in its task and toggle its existing window instead.
                navigation.markHomeStarted()
                val home = HomeWindow(
                    minimizeContainer = { navigator.minimizeWindowContainer() },
                    restoreContainer = { navigator.restoreWindowContainer() },
                    minimize = {
                        if (activity == null || activity.isFinishing ||
                            !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) false
                        else {
                            val minimized = navigator.minimizeWindowContainer()
                            if (!minimized) activity.decorHiddenByPlayer = true
                            navigation.homeHidden = true
                            Log.i("BiCoBiCo","Home hidden task=${activity.taskId} minimized=$minimized")
                            true
                        }
                    },
                    show = {
                        if (activity == null || activity.isFinishing || activity.isDestroyed) false
                        else {
                            val restored = if (activity.decorHiddenByPlayer) {
                                activity.decorHiddenByPlayer = false
                                true
                            } else navigator.restoreWindowContainer()
                            if (restored) {
                                navigation.homeHidden = false
                                Log.i("BiCoBiCo","Home container restored task=${activity.taskId}")
                            }
                            restored
                        }
                    }
                )
                navigation.restoreHomeContainer = { navigator.restoreWindowContainer() }
                navigation.homeWindow = home
                onDispose {
                    if (navigation.homeWindow === home) {
                        navigation.homeWindow = null
                        navigation.homeHidden = false
                    }
                }
            }
            Box(Modifier.windowConstraints(minWidth = 1100.dp, minHeight = 640.dp).fillMaxSize()
                .clip(RoundedCornerShape(24.dp)).windowMaterial()) {
                val context = LocalContext.current
                val account = remember { shared ?: Account(context).also { shared = it } }
                CommunityScope(account, opener.loading, navigator::openCreator) {
                    HomePage(account, historyVersion, navigation,
                        showPlayer = { navigator.openWindowContainer(PLAYER_WINDOW, "active") },
                        browse = { feed ->
                            opener.cancel()
                            singlePreview = null
                            viewer = account.user?.id ?: 0
                            watching = null
                            browsing = feed
                            navigator.openWindowContainer(PLAYER_WINDOW, "active")
                        }) {
                        openSingle(openScope,account,it) {
                            navigator.openWindowContainer(PLAYER_WINDOW,"active")
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun WindowContainerScope.Creator() {
        PicoTheme {
            val navigator = LocalSpatialNavigator.current
            val openScope = rememberCoroutineScope()
            val account = shared
            val mid = bundle?.getLong(CREATOR_MID) ?: 0L
            if (mid <= 0L) {
                LaunchedEffect(Unit) { navigator.closeWindowContainer() }
                return@PicoTheme
            }
            if (account != null) CommunityScope(account, opener.loading, { other ->
                if (canVisitCreator(other,mid)) navigator.openCreator(other)
            }) {
                key(mid,account.revision) {
                    CreatorPage(account,mid,back = { navigator.closeWindowContainer() }) { clip ->
                        openSingle(openScope,account,clip) {
                            navigator.openWindowContainer(PLAYER_WINDOW,"active")
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun WindowContainerScope.Player() {
        PicoTheme {
            val context = LocalContext.current
            val navigator = LocalSpatialNavigator.current
            val openScope = rememberCoroutineScope()
            // Observe the player window itself, not individual clips or focus changes in other apps.
            val playerFocused = LocalSpatialContainerStateManager.current.isFocused.value
            LaunchedEffect(playerFocused) {
                if (playerFocused) navigation.homeMaskDismissed = false
            }
            val storage = viewingPreferences(viewer)
            val prefs = remember(storage) { context.getSharedPreferences(storage,0) }
            val options = remember(prefs) { PlaybackOptions(prefs) }
            val panels = remember(prefs) {
                PlayerPanels().apply {
                    focusHeight = prefs.getInt("focusHeight",0).takeIf { it > 0 }
                    descending = prefs.getBoolean("descending",false)
                    newest = prefs.getBoolean("newest",false)
                }
            }
            LaunchedEffect(panels.focusHeight,panels.descending,panels.newest) {
                prefs.edit().remove("pictureRatio").putInt("focusHeight",panels.focusHeight ?: 0)
                    .putBoolean("descending",panels.descending).putBoolean("newest",panels.newest).apply()
            }
            val feed = browsing
            val account = shared
            if (account == null || feed != null && account.revision != feed.revision) {
                LaunchedEffect(feed) {
                    browsing = null
                    navigator.closeWindowContainer()
                }
                return@PicoTheme
            }
            // Follow the player window, including loading and empty feeds, across clip changes.
            if (account.autoHideHome) {
                val player = LocalView.current.context.hostActivity() ?: context.hostActivity()
                DisposableEffect(player) {
                    // Retain the original handle even if minimizing detaches Home's composition.
                    val home = navigation.homeWindow
                    val lifecycle = (player as? androidx.lifecycle.LifecycleOwner)?.lifecycle
                    // Restore before the last foreground window disappears. A normal pause
                    // (system UI or focus change) must leave Home hidden.
                    val closing = LifecycleEventObserver { _, event ->
                        Log.i("BiCoBiCo","Player lifecycle $event finishing=${player?.isFinishing}")
                        if (event == Lifecycle.Event.ON_DESTROY ||
                            event == Lifecycle.Event.ON_STOP && player?.isFinishing == true) {
                            Log.i("BiCoBiCo","Restoring Home after player close")
                            navigation.restoreOrLaunch(context)
                        }
                    }
                    lifecycle?.addObserver(closing)
                    home?.hide()
                    onDispose {
                        lifecycle?.removeObserver(closing)
                        navigation.restoreOrLaunch(context)
                    }
                }
            }
            if (feed != null) {
                FeedUpdates(feed,account)
                LaunchedEffect(feed) { panels.enterFeed() }
            }
            val clip = feed?.queue?.current ?: watching
            if (clip == null && feed != null) {
                WindowName(FEED_TITLE)
                EmptyFeed(feed) {
                    browsing = null
                    navigator.closeWindowContainer()
                }
            } else if (clip == null) {
                LaunchedEffect(Unit) { navigator.closeWindowContainer() }
            } else key(clip.key,clip.explicitPart,viewer,feed) {
                CommunityScope(account, opener.loading, navigator::openCreator) {
                    WatchPage(clip, storage, panels, options, navigation, feed, singlePreview,
                        open = { openSingle(openScope,account,it) }, record = { item ->
                        prefs.recordViewing(item)
                        historyVersion++
                    })
                }
            }
        }
    }
}
