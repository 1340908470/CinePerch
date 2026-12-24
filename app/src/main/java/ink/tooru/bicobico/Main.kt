package ink.tooru.bicobico

import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.foundation.dsl.*
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import com.pico.spatial.ui.platform.resize.ContainerResizeRestriction
import ink.tooru.bicobico.platform.CreatorActivity
import ink.tooru.bicobico.platform.PlayerActivity
import ink.tooru.bicobico.content.AppWindows
import ink.tooru.bicobico.content.CREATOR_WINDOW
import ink.tooru.bicobico.content.PLAYER_WINDOW
import ink.tooru.bicobico.content.registerFacingWindows
import ink.tooru.bicobico.player.PlayerSize

fun mainApp(scope: SpatialAppScope) = with(scope) {
    val windows = AppWindows()
    Stage(id = ink.tooru.bicobico.player.PANORAMA_STAGE) {
        ink.tooru.bicobico.player.PanoramaScene()
    }
    WindowContainer(id = "Gallery", form = Form.Planar,
        targetActivity = ink.tooru.bicobico.platform.GalleryActivity::class.java,
        defaultSize = WindowContainerSize(width = 1144.dp, height = 740.dp),
        enableMaterialBackground = false) {
        ink.tooru.bicobico.content.GalleryWindow(bundle)
    }
    DefaultWindowContainer {
        with(windows) { Landing() }
    }
    WindowContainer(id = CREATOR_WINDOW, form = Form.Planar,
        targetActivity = CreatorActivity::class.java,
        enableMaterialBackground = false,
        defaultSize = WindowContainerSize(width = 960.dp, height = 740.dp)) {
        with(windows) { Creator() }
    }
    val playerSize = PlayerSize.HOME
    WindowContainer(id = PLAYER_WINDOW, form = Form.Planar,
        targetActivity = PlayerActivity::class.java,
        resizeType = ContainerResizeType.ContentSize,
        defaultResizeRestriction = ContainerResizeRestriction.NonUniformResizable,
        defaultSize = WindowContainerSize(width = playerSize.windowWidth.dp, height = playerSize.windowHeight.dp),
        enableMaterialBackground = false) {
        with(windows) { Player() }
    }
    registerFacingWindows(windows)
}
