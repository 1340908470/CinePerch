package ink.tooru.bicobico.player

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.SortAsUIElementComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import kotlin.math.roundToInt

internal const val MIN_BRIGHTNESS = .12f

// The settings slider displays whole percentages. A displayed 100% must have no tint.
internal fun videoBrightness(value: Float): Float {
    if (!value.isFinite()) return 1f
    val level = value.coerceIn(MIN_BRIGHTNESS,1f)
    return if ((level * 100).roundToInt() == 100) 1f else level
}

// Real-time 3D applies brightness in its shader. A second pass would darken it twice.
internal fun panelOpacity(value: Float, stereo: Boolean) = if (stereo) 0f else 1f - videoBrightness(value)

/**
 * Shares the decoder's mesh, including its curvature, fitted bounds and rounded corners.
 * The video owns the mesh. Release the child before closing the surface or replacing its mesh.
 */
internal class PanelBrightness {
    private var layer: ModelEntity? = null
    private var material: UnlitMaterial? = null
    private var boundMesh: MeshResource? = null

    fun update(parent: Entity, mesh: MeshResource, opacity: Float): Boolean {
        if (opacity <= 0f) {
            close()
            return true
        }
        try {
            val child = layer
            if (child == null) {
                val tint = UnlitMaterial.create(BlendingMode.TRANSPARENT)
                material = tint
                tint.setBaseColor(Color4.BLACK)
                tint.setOpacity(opacity)
                tint.setDepthWrite(false)
                val model = ModelEntity(mesh,tint)
                layer = model
                // Just in front of the video, behind gaze targets, subtitles and danmaku.
                model.components[TransformComponent::class.java]?.setPosition(Vector3(0f,0f,.0005f))
                model.components.set(SortAsUIElementComponent(distanceBias = -.0025f))
                check(parent.addChild(model))
            } else {
                if (boundMesh !== mesh) requireNotNull(child.components[ModelComponent::class.java]).mesh = mesh
                requireNotNull(material).setOpacity(opacity)
            }
            boundMesh = mesh
            return true
        } catch (e: LinkageError) {
            return unavailable(e)
        } catch (e: Exception) {
            return unavailable(e)
        }
    }

    private fun unavailable(error: Throwable): Boolean {
        Log.w("CinePerch","Video brightness material unavailable: ${error.javaClass.simpleName}")
        close()
        return false
    }

    fun close() {
        layer?.destroy()
        layer = null
        boundMesh = null
        material?.close()
        material = null
    }
}
