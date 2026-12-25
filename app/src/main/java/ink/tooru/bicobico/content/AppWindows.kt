package ink.tooru.bicobico.content

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import android.view.View
import ink.tooru.bicobico.R
import ink.tooru.bicobico.platform.LaunchActivity
import ink.tooru.bicobico.platform.FacingHomeActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import com.pico.spatial.ui.design.menu.Menu
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import com.pico.spatial.ui.design.menu.rememberMenuPositionProvider
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.activity.ComponentActivity
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.*
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.containers.LocalWindowContainerParamsUpdater
import com.pico.spatial.ui.platform.containers.WindowContainerParamsUpdater
import com.pico.spatial.ui.platform.resize.CaptionBarType
import com.pico.spatial.ui.platform.containers.WindowContainerScope
import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.PictureRatio
import ink.tooru.bicobico.player.PictureFit
import ink.tooru.bicobico.player.PlayerSize
import ink.tooru.bicobico.player.PANEL_WIDTH_DP
import ink.tooru.bicobico.player.ScreenGeometry
import ink.tooru.bicobico.player.ScreenLayout

internal const val DEFAULT_PANEL_TILT = 10
internal val panelTiltRange = 1..30
internal const val DEFAULT_PLAYER_BAR_TILT = 6
internal val playerBarTiltRange = 0..20

// Earlier versions stored the negative of the displayed tilt magnitude.
internal fun restorePlayerBarTilt(saved: Int) =
    kotlin.math.abs(saved.toLong()).coerceAtMost(playerBarTiltRange.last.toLong()).toInt()

// Each panel turns about the edge next to the video, keeping the gap constant.
internal fun panelRotation(side: SubwindowPlacement, angle: Float): Rotation3D {
    val left = side == SubwindowPlacement.Left
    return Rotation3D(angle,if (left) RotationAxis3D.Y else -RotationAxis3D.Y,
        if (left) NormalizedPoint3D.Right else NormalizedPoint3D.Left)
}

internal fun Modifier.windowMaterial() = backgroundMaterial(enable = true, style = Material.Thick)

// Work in the panel's local coordinates. Both edges stay inside the panel
// even when the trigger is next to the video or on the outermost card.
internal fun panelPopupLeft(center: Int, panelWidth: Int, menuWidth: Int, inset: Int): Int {
    val room = panelWidth - menuWidth
    if (room <= 0) return room / 2
    val margin = minOf(inset,room / 2)
    return (center - menuWidth / 2).coerceIn(margin,room - margin)
}

// Window chrome follows the volume's front face, while a regular Compose root
// is drawn on its back. Attach the material, content and input to one surface.
@Composable
internal fun CaptionSurface(width: Dp, height: Dp, radius: Dp, content: @Composable (Modifier) -> Unit) {
    val host = LocalView.current
    DisposableEffect(host) {
        // The transparent host must not intercept gaze or pinch events.
        host.rootSurfaceControl?.setTouchableRegion(android.graphics.Region())
        onDispose { host.rootSurfaceControl?.setTouchableRegion(null) }
    }
    Augment(anchor = NormalizedPoint3D.TopFront, alignment = AugmentContentAlignment.TopCenter,
        offset = DpOffset3D(0.dp,0.dp,0.dp), enableMaterialBackground = false,cornerRadius = radius) {
        content(Modifier.size(width,height))
    }
}

@Composable
internal fun PlayerCanvas(bounds: Modifier, facing: Boolean, content: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(bounds) {
        val footer = PlayerSize.footer(maxHeight.value).dp
        if (!facing) {
            content(Modifier.fillMaxSize().padding(bottom = footer))
        } else {
            // The Augment has independent depth bounds so curved edges aren't clipped.
            val height = maxHeight - footer
            CaptionSurface(maxWidth,height,22.dp,content)
        }
    }
}

@Composable
internal fun PlayerSideWindow(side: SubwindowPlacement, geometry: ScreenGeometry, sideHeight: Int, content: @Composable () -> Unit) {
    val pose = geometry.side
    // Both hinges move in the very same frame as the mesh. Never ease just their yaw.
    val angle = if (geometry.mode == ScreenLayout.CYLINDER) pose.angle
        else animateFloatAsState(pose.angle,tween(180),label = "侧面板倾斜").value
    val leftSide = side == SubwindowPlacement.Left
    val popups = remember { mutableStateListOf<PlayerPopupAnchor>() }
    val anchor = if (leftSide) NormalizedPoint3D.TopLeftFront else NormalizedPoint3D.TopRightFront
    val alignment = if (leftSide) AugmentContentAlignment.TopRight else AugmentContentAlignment.TopLeft
    val gap = if (leftSide) (-pose.x).dp else pose.x.dp
    val depth = pose.z.dp
    val rotation = panelRotation(side,angle)
    val panelWidth = PANEL_WIDTH_DP.dp
    Augment(
        anchor = anchor, alignment = alignment, offset = DpOffset3D(gap,0.dp,depth),
        rotation3D = rotation, cornerRadius = 24.dp, enableMaterialBackground = false
    ) {
        var bounds by remember { mutableStateOf<IntRange?>(null) }
        Box(Modifier.size(panelWidth,sideHeight.dp).glassWindow(RoundedCornerShape(24.dp),Material.Thick)
            .onGloballyPositioned {
            val left = it.positionInWindow().x.roundToInt()
            bounds = left until left + it.size.width
        }) {
            CompositionLocalProvider(LocalTiltedPanel provides bounds, LocalPlayerPopups provides popups) {
                content()
            }
        }
    }
    popups.forEach { popup ->
        val x = popup.center ?: return@forEach
        key(popup) {
            // The same hinge, width and rotation keep the menu parallel to the
            // panel. Lift its entire surface, including the rounded background.
            Augment(anchor = anchor, alignment = alignment, rotation3D = rotation,
                offset = DpOffset3D(gap,popup.top,depth + 12.dp),enableMaterialBackground = false) {
                val density = LocalDensity.current
                val above = popup.top + popup.height / 2 > sideHeight.dp / 2
                val provider = remember(x,popup.height,above,density) {
                    val center = with(density) { (panelWidth / 2 + x).roundToPx() }
                    val inset = with(density) { 16.dp.roundToPx() }
                    val clearance = with(density) { 8.dp.roundToPx() }
                    val height = with(density) { popup.height.roundToPx() }
                    object : PopupPositionProvider {
                        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                            layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                            val left = panelPopupLeft(center,anchorBounds.width,popupContentSize.width,inset)
                            val y = if (above) -clearance - popupContentSize.height else height + clearance
                            return anchorBounds.topLeft + IntOffset(left,y)
                        }
                    }
                }
                Box(Modifier.size(panelWidth,1.dp)) {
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
    var draggedAspect by mutableStateOf<Float?>(null)
        private set
    private var regularAspect: Float? = null
    var resizeRequest by mutableIntStateOf(0)
        private set

    fun selectRatio(value: PictureRatio) {
        ratio = value
        draggedAspect = null
        regularAspect = null
        if (value == PictureRatio.AUTO) fit = PictureFit.FIT
        resizeRequest++
    }

    fun target(panels: PlayerPanels, sourceAspect: Float) =
        PlayerSize.fit(panels.requestedHeight,draggedAspect ?: ratio.resolve(sourceAspect))

    fun toggleFocus(panels: PlayerPanels, layout: PlayerSize, preferredAspect: Float) {
        if (panels.focused) draggedAspect = regularAspect else regularAspect = draggedAspect
        panels.toggleFocus(layout.height,draggedAspect ?: preferredAspect)
    }

    fun scale(panels: PlayerPanels, height: Int) {
        panels.currentHeight = height
        resizeRequest++
    }

    fun reset(panels: PlayerPanels, bothModes: Boolean = false) {
        if (bothModes) panels.resetScales() else panels.currentHeight = panels.homeSize.height
        selectRatio(PictureRatio.AUTO)
    }

    // System drags update the user's preferred height without scheduling a resize
    // back to the OS. A clip change drops the custom shape but keeps the height.
    fun recordDrag(panels: PlayerPanels, canvas: PlayerSize, sourceAspect: Float) {
        if (canvas.height != target(panels,sourceAspect).height) panels.currentHeight = canvas.height
        val natural = PlayerSize.fit(canvas.height,ratio.resolve(sourceAspect))
        draggedAspect = canvas.aspect.takeUnless {
            natural.matchesWindow(canvas.width.toFloat(),canvas.windowHeight.toFloat())
        }
    }
}

/** Only deliberate size changes are preferences. Never save OS acknowledgements or aspect clamps. */
internal class PlayerPanels(
    val homeSize: PlayerSize = PlayerSize.HOME,
    normalScale: Float = 1f,
    focusScale: Float = 0f,
    private val saveScale: (focused: Boolean, scale: Float) -> Unit = { _, _ -> }
) {
    private fun restoredHeight(scale: Float): Int? =
        scale.takeIf { it.isFinite() && it > 0f }?.let {
            (homeSize.height * it).roundToInt().coerceIn(PlayerSize.MIN,PlayerSize.MAX)
        }
    private var preferredFocusHeight = restoredHeight(focusScale)
    var pictureHeight by mutableIntStateOf(restoredHeight(normalScale) ?: homeSize.height)
        private set
    var locked by mutableStateOf(false)
    var focusHeight by mutableStateOf<Int?>(null)
        private set
    val focused get() = focusHeight != null
    // A temporary width cap on an ultrawide clip must not carry into the next clip.
    val requestedHeight get() = if (focused) preferredFocusHeight ?: currentHeight else pictureHeight
    // PICO applies the resize and caption mode through the same window host.
    // Wait for layout acknowledgement (or its bounded timeout) before changing the bar.
    var sizedForFocus by mutableStateOf(false)
        private set
    fun windowSized(forFocus: Boolean) {
        if (forFocus == focused) sizedForFocus = forFocus
    }
    var currentHeight: Int
        get() = focusHeight ?: pictureHeight
        set(value) {
            val height = value.coerceIn(PlayerSize.MIN,PlayerSize.MAX)
            if (focused) {
                preferredFocusHeight = height
                focusHeight = height
            } else pictureHeight = height
            saveScale(focused,height.toFloat() / homeSize.height)
        }
    var focusSettings by mutableStateOf(false)
    fun resetScales() {
        pictureHeight = homeSize.height
        preferredFocusHeight = null
        if (focused) focusHeight = pictureHeight
        saveScale(false,1f)
        saveScale(true,0f)
    }
    fun toggleFocus(height: Int, aspect: Float) {
        focusSettings = false
        // Only an explicit focus adjustment overrides the current size on entry.
        focusHeight = if (focused) null else PlayerSize.fit(preferredFocusHeight ?: height,aspect).height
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
    var activePlayer: String? = null
    val playerId get() = activePlayer ?: if (CinemaSettings.faceViewer) FACING_PLAYER else PLAYER_WINDOW
    // Snapshot on player open. A hidden/minimized Home must not resize a running player.
    var homeSize by mutableStateOf(PlayerSize.HOME)
    var homeWindow by mutableStateOf<HomeWindow?>(null)
        private set
    val homeHidden get() = homeWindow?.hiddenByPlayerNow == true
    var search by mutableStateOf<SearchRequest?>(null)
    var playingClip by mutableStateOf<Clip?>(null)
    var requestedPlayback by mutableStateOf<RequestedPlayback?>(null)
    var selectionRevision = 0L
        private set

    fun userSelectedVideo() {
        selectionRevision++
        requestedPlayback?.result?.complete(ink.tooru.bicobico.assistant.rejected("已切换视频"))
        requestedPlayback = null
    }
    var homeMaskDismissed by mutableStateOf(false)
    private var detachedRestore: (() -> Boolean)? = null
    private var homeRestarted = false

    fun attachHome(home: HomeWindow) {
        homeWindow = home
        detachedRestore = null
        homeRestarted = false
    }

    fun detachHome(home: HomeWindow) {
        if (homeWindow !== home) return
        // Some devices detach the Home composition on minimize. Retain only
        // the container restore callback until Home returns.
        detachedRestore = home.restoreContainer.takeIf { home.hiddenByPlayerNow }
        homeWindow = null
    }

    fun restorePlayerHome(bringToFront: () -> Boolean): Boolean {
        val home = homeWindow
        if (home != null && !home.hiddenByPlayerNow) return false
        if (home == null && homeRestarted) return true
        if (home?.restore() == true) return true
        val restore = home?.restoreContainer ?: detachedRestore
        if (restore?.invoke() != true && !bringToFront()) return false
        // A successful fallback must also unhide the page and its navigation.
        home?.markRestored()
        if (homeWindow == null) {
            detachedRestore = null
            homeRestarted = true
        }
        return true
    }

    fun restoreOrLaunch(context: Context) = restorePlayerHome { bringHomeToFront(context) }

    private fun bringHomeToFront(context: Context): Boolean {
        val task = context.getSystemService(ActivityManager::class.java)?.appTasks?.firstOrNull {
            val type = it.taskInfo.baseActivity?.className
            type == LaunchActivity::class.java.name || type == FacingHomeActivity::class.java.name
        }
        if (task != null) {
            Log.i("CinePerch","Bringing Home task to front task=${task.taskInfo.taskId}")
            task.moveToFront()
            return true
        }
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return false
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
            android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
            android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        Log.i("CinePerch","Launching Home activity")
        context.startActivity(intent)
        return true
    }

    fun searchTag(context: Context, tag: String) {
        val term = tagKeyword(tag)
        if (term.isEmpty()) return
        search = SearchRequest(term)
        if (homeHidden || homeWindow == null) restoreOrLaunch(context)
        else bringHomeToFront(context)
    }
}
// Only restore a window that this player actually minimized.
internal class HomeWindow(private val minimize: () -> Boolean, private val show: () -> Boolean,
                          val minimizeContainer: () -> Boolean = { false }, val restoreContainer: () -> Boolean = { false }) {
    var hiddenByPlayerNow by mutableStateOf(false)
        private set
    fun hide() {
        if (!hiddenByPlayerNow) hiddenByPlayerNow = minimize()
    }
    fun restore(): Boolean {
        if (!hiddenByPlayerNow || !show()) return false
        markRestored()
        return true
    }
    fun markRestored() {
        hiddenByPlayerNow = false
    }
}

internal const val PLAYER_WINDOW = "Player"
internal const val CREATOR_WINDOW = "Creator"
internal const val FACING_HOME = "FacingHome"
internal const val FACING_PLAYER = "FacingPlayer"
internal const val FACING_CREATOR = "FacingCreator"
internal const val FACING_GALLERY = "FacingGallery"
private const val CREATOR_MID = "profileMid"

internal fun creatorWindowTag(mid: Long): String {
    require(mid > 0)
    return "profile-$mid"
}

private fun SpatialNavigator.openCreator(mid: Long) {
    if (mid <= 0) return
    openWindowContainer(if (CinemaSettings.faceViewer) FACING_CREATOR else CREATOR_WINDOW,tag = creatorWindowTag(mid),
        bundle = Bundle().apply { putLong(CREATOR_MID,mid) })
}

@Composable
private fun PlayerCaption(autoHide: Boolean) {
    val updater = LocalWindowContainerParamsUpdater.current
    val onStage = LocalSpatialContainerStateManager.current.isOnstage.value
    // Newly created windows start in Default. A no-op has no event to acknowledge.
    var applied by remember(updater) { mutableStateOf<Boolean?>(false) }
    LaunchedEffect(updater,autoHide,onStage) {
        if (!onStage || applied == autoHide) return@LaunchedEffect
        val mode = if (autoHide) CaptionBarType.AutomaticHide else CaptionBarType.Default
        // A cancelled or timed out request must not suppress a later retry.
        applied = null
        repeat(2) { attempt ->
            when (val result = updater.setCaptionBarType(mode)) {
                is WindowContainerParamsUpdater.UpdateResult.Failure -> {
                    if (attempt == 0) kotlinx.coroutines.delay(280L)
                    else Log.w("CinePerch","Caption bar $mode failed: ${result.reason}")
                }
                else -> {
                    applied = autoHide
                    Log.i("CinePerch","Window caption bar $mode")
                    return@LaunchedEffect
                }
            }
        }
    }
}

internal class AppWindows {
    private val navigation = HomeNavigation()
    private var watching by mutableStateOf<Clip?>(null)
    private var browsing by mutableStateOf<WatchFeed?>(null)

    private val opener = SingleOpener()
    private var singlePreview by mutableStateOf<VideoPreview?>(null)

    private fun openSingle(scope: kotlinx.coroutines.CoroutineScope, account: Account, clip: Clip,
                           request: RequestedPlayback? = null, show: () -> Unit = {}) {
        if (request == null) navigation.userSelectedVideo()
        val revision = account.revision
        opener.open(scope,clip) { preview ->
            if (account.revision != revision) return@open
            if (request != null && (!request.result.isActive || !CinemaSettings.assistant)) return@open
            navigation.requestedPlayback = request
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

    private var facingHomeReady by mutableStateOf(false)

    @Composable
    fun WindowContainerScope.Landing() {
        // The manifest launcher stays planar. Only dismiss it once the native tilted
        // Home actually came up. A failed launch must leave a usable settings page.
        var redirect by remember { mutableStateOf(CinemaSettings.faceViewer || facingHomeReady) }
        if (!redirect) {
            Home()
            return
        }
        val navigator = LocalSpatialNavigator.current
        LaunchedEffect(navigator) {
            val shown = try {
                if (facingHomeReady) navigation.homeWindow?.restore()
                navigator.openWindowContainer(FACING_HOME,"primary")
                withTimeoutOrNull(3500) { snapshotFlow { facingHomeReady }.first { it } } == true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("CinePerch","Tilted Home unavailable: ${e.javaClass.simpleName}")
                false
            }
            if (shown) navigator.closeWindowContainer() else redirect = false
        }
    }

    @Composable
    fun WindowContainerScope.Home(facing: Boolean = false) {
        PicoTheme {
            WindowName(LocalContext.current.getString(R.string.app_name))
            val navigator = LocalSpatialNavigator.current
            val openScope = rememberCoroutineScope()
            val activity = LocalView.current.context.hostActivity() as? ComponentActivity
                ?: LocalContext.current.hostActivity() as? ComponentActivity
            val updater = LocalWindowContainerParamsUpdater.current
            DisposableEffect(activity) {
                // Finishing Player can make the app ineligible for background activity starts.
                // Keep Home in its task and toggle its existing window instead.
                if (facing) facingHomeReady = true
                val caption = HomeCaption(openScope) { mode ->
                    val state = activity?.lifecycle?.currentStateFlow?.first {
                        it.isAtLeast(Lifecycle.State.STARTED) || it == Lifecycle.State.DESTROYED
                    }
                    if (activity == null || state == Lifecycle.State.DESTROYED || activity.isFinishing) {
                        return@HomeCaption false
                    }
                    try {
                        val result = updater.setCaptionBarType(mode)
                        if (result is WindowContainerParamsUpdater.UpdateResult.Failure) {
                            Log.w("CinePerch","Home caption bar $mode failed: ${result.reason}")
                            false
                        } else {
                            Log.i("CinePerch","Home caption bar $mode")
                            true
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("CinePerch","Home caption unavailable: ${e.javaClass.simpleName}")
                        false
                    }
                }
                var hiddenDecor = false
                val resume = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME && hiddenDecor && activity != null) {
                        activity.window.decorView.post {
                            if (hiddenDecor && !activity.isFinishing && !activity.isDestroyed) {
                                activity.window.decorView.visibility = View.GONE
                            }
                        }
                    }
                }
                activity?.lifecycle?.addObserver(resume)
                val home = HomeWindow(
                    minimizeContainer = { navigator.minimizeWindowContainer() },
                    restoreContainer = { navigator.restoreWindowContainer() },
                    minimize = {
                        if (activity == null || activity.isFinishing || activity.isDestroyed) false
                        else {
                            // A headset may have gone to sleep between the two window opens.
                            // Still hide the decor in that case, before the next onResume.
                            val minimized = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                                navigator.minimizeWindowContainer()
                            if (!minimized) {
                                hiddenDecor = true
                                activity.window.decorView.visibility = View.GONE
                                caption.setHidden(true)
                            }
                            Log.i("CinePerch","Home hidden task=${activity.taskId} minimized=$minimized")
                            true
                        }
                    },
                    show = {
                        if (activity == null || activity.isFinishing || activity.isDestroyed) false
                        else {
                            val restored = if (hiddenDecor) {
                                hiddenDecor = false
                                activity.window.decorView.visibility = View.VISIBLE
                                caption.setHidden(false)
                                true
                            } else navigator.restoreWindowContainer()
                            if (restored) Log.i("CinePerch","Home container restored task=${activity.taskId}")
                            restored
                        }
                    }
                )
                navigation.attachHome(home)
                onDispose {
                    caption.dispose()
                    activity?.lifecycle?.removeObserver(resume)
                    if (facing) facingHomeReady = false
                    navigation.detachHome(home)
                }
            }
            val density = LocalDensity.current
            Box(Modifier.windowConstraints(minWidth = PlayerSize.HOME_MIN_WIDTH.dp, minHeight = PlayerSize.HOME_MIN_HEIGHT.dp).fillMaxSize()
                .onSizeChanged { size ->
                    if (size.width > 0 && size.height > 0 && !navigation.homeHidden) with(density) {
                        navigation.homeSize = PlayerSize.fromHome(
                            size.width.toDp().value.roundToInt(), size.height.toDp().value.roundToInt())
                    }
                }) {
                val context = LocalContext.current
                val account = remember { shared ?: Account(context).also { shared = it } }
                BindAssistantHome(navigation)
                BindAssistantSelection(navigation,account,navigator::openCreator) { clip, request ->
                    openSingle(openScope,account,clip,request) {
                        navigator.openWindowContainer(navigation.playerId,"active")
                    }
                }
                CommunityScope(account, opener.loading, navigator::openCreator) {
                    HomePage(account, historyVersion, navigation, facing,
                        showPlayer = { navigator.openWindowContainer(navigation.playerId, "active") },
                        browse = { feed ->
                            navigation.userSelectedVideo()
                            opener.cancel()
                            singlePreview = null
                            viewer = account.user?.id ?: 0
                            watching = null
                            browsing = feed
                            navigator.openWindowContainer(navigation.playerId, "active")
                        }) {
                        openSingle(openScope,account,it) {
                            navigator.openWindowContainer(navigation.playerId,"active")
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
                            navigator.openWindowContainer(navigation.playerId,"active")
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun WindowContainerScope.Player(id: String = PLAYER_WINDOW) {
        DisposableEffect(id) {
            navigation.activePlayer = id
            onDispose { if (navigation.activePlayer == id) navigation.activePlayer = null }
        }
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
            // Ratios are relative to this window's Home, scoped to the current account.
            val panels = remember(prefs) {
                PlayerPanels(navigation.homeSize,prefs.getFloat("playerScale",1f),
                    prefs.getFloat("focusScale",0f)) { focused, scale ->
                    prefs.edit().putFloat(if (focused) "focusScale" else "playerScale",scale).apply()
                }.apply {
                    descending = prefs.getBoolean("descending",false)
                    newest = prefs.getBoolean("newest",false)
                }
            }
            PlayerCaption(panels.sizedForFocus)
            LaunchedEffect(panels.descending,panels.newest) {
                prefs.edit().remove("pictureRatio")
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
                        Log.i("CinePerch","Player lifecycle $event finishing=${player?.isFinishing}")
                        if (event == Lifecycle.Event.ON_DESTROY ||
                            event == Lifecycle.Event.ON_STOP && player?.isFinishing == true) {
                            Log.i("CinePerch","Restoring Home after player close")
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
