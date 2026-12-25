package ink.tooru.bicobico.content

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.foundation.dsl.*
import com.pico.spatial.ui.platform.resize.CaptionBarType
import com.pico.spatial.ui.platform.resize.ContainerResizeRestriction
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import com.pico.spatial.ui.platform.resize.VolumeBasePanelType
import ink.tooru.bicobico.platform.FacingCreatorActivity
import ink.tooru.bicobico.platform.FacingGalleryActivity
import ink.tooru.bicobico.platform.FacingHomeActivity
import ink.tooru.bicobico.platform.FacingPlayerActivity
import ink.tooru.bicobico.player.PlayerSize

// PICO draws the caption on the front of the volume. Register the same depth for
// every tilted window so that equal sizes share the same reference plane.
private val facingDepth = 320.dp

@Composable
internal fun FacingPanel(radius: Dp, hidden: Boolean = false, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        CaptionSurface(maxWidth,maxHeight,radius) { panel ->
            // If PICO declines minimize, hiding the activity decor alone leaves this
            // separate surface behind. Keep search and scroll state composed, but
            // don't place the page or its glass, resize its grid, or expose actions.
            val bounds = if (hidden) Modifier.size(1.dp).clearAndSetSemantics {}
                .layout { _, limits -> layout(limits.minWidth,limits.minHeight) {} }
            else panel
            Box(bounds) { content() }
        }
    }
}

internal fun SpatialAppScope.registerFacingWindows(windows: AppWindows) {
    val playerSize = PlayerSize.HOME
    // Tilted alignment is a container creation option. Keep every window's controls
    // and hit testing in one native coordinate system, including the player Augments.
    WindowContainer(id = FACING_HOME, form = Form.Volumetric,
        targetActivity = FacingHomeActivity::class.java,
        defaultCaptionBarType = CaptionBarType.Default,
        worldScale = WorldScale.Dynamic, volumeAlignment = VolumeAlignment.Tilted,
        defaultVolumeBasePanelType = VolumeBasePanelType.None,
        resizeType = ContainerResizeType.ContentSize,
        defaultResizeRestriction = ContainerResizeRestriction.NonUniformResizable,
        defaultSize = WindowContainerSize(width = playerSize.width.dp,height = playerSize.height.dp,depth = facingDepth),
        enableMaterialBackground = false) {
        with(windows) { Home(facing = true) }
    }
    WindowContainer(id = FACING_PLAYER, form = Form.Volumetric,
        targetActivity = FacingPlayerActivity::class.java,
        worldScale = WorldScale.Dynamic, volumeAlignment = VolumeAlignment.Tilted,
        defaultVolumeBasePanelType = VolumeBasePanelType.None,
        resizeType = ContainerResizeType.ContentSize,
        defaultResizeRestriction = ContainerResizeRestriction.NonUniformResizable,
        // The player attaches to the caption face. A shallow host keeps its apparent
        // size close to a regular window and leaves the curvature outside the volume.
        defaultSize = WindowContainerSize(width = playerSize.windowWidth.dp,height = playerSize.windowHeight.dp,depth = facingDepth),
        enableMaterialBackground = false) {
        with(windows) { Player(FACING_PLAYER) }
    }
    WindowContainer(id = FACING_CREATOR, form = Form.Volumetric,
        targetActivity = FacingCreatorActivity::class.java,
        worldScale = WorldScale.Dynamic, volumeAlignment = VolumeAlignment.Tilted,
        defaultVolumeBasePanelType = VolumeBasePanelType.None,
        defaultSize = WindowContainerSize(width = 960.dp,height = 740.dp,depth = facingDepth),
        enableMaterialBackground = false) {
        FacingPanel(32.dp) { with(windows) { Creator() } }
    }
    WindowContainer(id = FACING_GALLERY, form = Form.Volumetric,
        targetActivity = FacingGalleryActivity::class.java,
        worldScale = WorldScale.Dynamic, volumeAlignment = VolumeAlignment.Tilted,
        defaultVolumeBasePanelType = VolumeBasePanelType.None,
        defaultSize = WindowContainerSize(width = 1144.dp,height = 740.dp,depth = facingDepth),
        enableMaterialBackground = false) {
        FacingPanel(24.dp) { GalleryWindow(bundle) }
    }
}
