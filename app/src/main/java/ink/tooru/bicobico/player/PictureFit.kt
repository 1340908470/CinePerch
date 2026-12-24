package ink.tooru.bicobico.player

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3

internal enum class PictureFit(val label: String) { FIT("完整显示"), STRETCH("拉伸"), CROP("裁切") }

internal data class VideoRect(val width: Float = 1f,val height: Float = 1f,
                              val u: Float = 1f,val v: Float = 1f)

internal data class PanelGeometry(val width: Float, val height: Float, val source: Float, val fit: PictureFit, val arc: Int)

// A mesh created before the decoder is ready isn't proof that the live component
// retained it. Rebind once per surface generation, never on ordinary playback ticks.
internal class PanelBinding {
    private var installed: PanelGeometry? = null
    private var generation = -1

    fun needsUpdate(panel: PanelGeometry, surface: Int) =
        panel != installed || (panel.arc > 0 && surface != generation)

    fun applied(panel: PanelGeometry, surface: Int) {
        installed = panel
        generation = surface
    }
}

internal fun videoRect(source: Float,frame: Float,fit: PictureFit): VideoRect {
    if (source <= 0 || frame <= 0 || !source.isFinite() || !frame.isFinite()) return VideoRect()
    val x = (source/frame).coerceAtMost(1f)
    val y = (frame/source).coerceAtMost(1f)
    return when (fit) {
        PictureFit.FIT -> VideoRect(width = x,height = y)
        PictureFit.STRETCH -> VideoRect()
        PictureFit.CROP -> VideoRect(u = y,v = x)
    }
}

// Change geometry and texture coordinates only. The decoder and its playback clock stay attached.
internal fun videoMesh(w: Float,h: Float,source: Float,fit: PictureFit,arc: Int = 0): MeshResource {
    val rect = videoRect(source,w/h,fit)
    if (arc > 0) {
        val strip = cylinderStrip(w*rect.width,h*rect.height,arc,rect)
        val triangles = buildList {
            for (i in 0 until strip.size-2 step 2) {
                add(i); add(i+1); add(i+2)
                add(i+2); add(i+1); add(i+3)
            }
        }
        val mesh = MeshModel(strip.map { Vector3(it.x,it.y,it.z) },triangles,
            uv0 = strip.map { Vector2(it.u,it.v) })
        return MeshResource.createWithMeshModel(mesh,name = "CinePerchCylinder")
    }
    val panel = MeshResource.createVideoPanel(w*rect.width,h*rect.height,0.012f)
    if (rect.u > .999f && rect.v > .999f) return panel
    try {
        val pos = panel.getPositions()
        val uv = requireNotNull(panel.getUv0())
        val indices = panel.getTriangleIndices()
        check(indices.isNotEmpty() && pos.size/3 == uv.size/2)
        val points = List(pos.size/3) { i -> Vector3(pos[i*3],pos[i*3+1],pos[i*3+2]) }
        val mapped = List(points.size) { i ->
            Vector2(.5f+(uv[i*2]-.5f)*rect.u,.5f+(uv[i*2+1]-.5f)*rect.v)
        }
        val model = MeshModel(points,indices.toList(),uv0 = mapped)
        return MeshResource.createWithMeshModel(model,name = "CroppedVideo")
    } finally { panel.close() }
}
