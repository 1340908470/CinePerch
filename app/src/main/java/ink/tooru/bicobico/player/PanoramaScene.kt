package ink.tooru.bicobico.player

import android.util.Log
import androidx.compose.runtime.*
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.VideoComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.VideoMaterial
import com.pico.spatial.core.ecs.video.VideoDimensionMode
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import kotlinx.coroutines.launch
import kotlin.math.*

internal const val PANORAMA_STAGE = "Panorama"

// PICO has one Full Space stage per application. The window retains decoder ownership.
internal object PanoramaStage {
    var owner by mutableStateOf<Playback?>(null)
    fun clear(session: Playback) {
        if (owner !== session) return
        session.setStageVisible(false)
        owner = null
    }
}

@Composable
internal fun PanoramaScene() {
    val session = PanoramaStage.owner ?: return
    DisposableEffect(session) {
        onDispose { PanoramaStage.clear(session) }
    }
    key(session,session.stageFormat.split) { SphereView(session) }
}

@Composable
private fun SphereView(session: Playback) {
    val navigator = LocalSpatialNavigator.current
    val scope = rememberCoroutineScope()
    val resources = remember(session) { SphereResources() }
    DisposableEffect(resources) { onDispose { resources.close() } }
    SpatialView(initial = { content, _ ->
        try {
            val entity = resources.attach(session)
            content.addEntity(entity)
            session.setStageVisible(true)
            Log.i("CinePerch","Panorama stage ready "+session.stageFormat)
        } catch (error: Exception) {
            Log.e("CinePerch","Cannot attach panorama",error)
            scope.launch { navigator.closeStage() }
        }
    })
}

private class SphereResources {
    private var mesh: MeshResource? = null
    private var material: VideoMaterial? = null
    private var entity: Entity? = null

    fun attach(session: Playback): Entity {
        val sphere = sphereMesh().also { mesh = it }
        val mode = if (session.stageFormat.split) VideoDimensionMode.SIDE_BY_SIDE else VideoDimensionMode.MONO
        val mat = VideoMaterial(BlendingMode.OPAQUE,mode,MaterialCullingMode.NONE).also { material = it }
        mat.bindSurfaceRenderTexture(session.stageTexture())
        return Entity().also {
            entity = it
            it.components.set(VideoComponent(sphere,mat))
        }
    }

    fun close() {
        entity?.destroy()
        material?.close()
        mesh?.close()
    }
}

private fun sphereMesh(): MeshResource {
    val columns = 128
    val rows = 64
    val xyz = ArrayList<Vector3>()
    val uv = ArrayList<Vector2>()
    val indices = ArrayList<Int>()
    for (j in 0..rows) {
        val v = j.toFloat()/rows
        val latitude = (.5-v)*PI
        for (i in 0..columns) {
            val u = i.toFloat()/columns
            val longitude = (u-.5)*PI*2
            val radius = 40.0
            val horizontal = radius*cos(latitude)
            xyz.add(Vector3((horizontal*sin(longitude)).toFloat(),(1.6+radius*sin(latitude)).toFloat(),
                (-horizontal*cos(longitude)).toFloat()))
            uv.add(Vector2(u,1f-v))
            if (i < columns && j < rows) {
                val a = j*(columns+1)+i
                val b = a+columns+1
                indices.addAll(listOf(a,b,a+1,a+1,b,b+1))
            }
        }
    }
    return MeshResource.createWithMeshModel(MeshModel(xyz,indices,uv0 = uv),name = "Panorama")
}
