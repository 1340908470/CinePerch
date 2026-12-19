package ink.tooru.bicobico

import ink.tooru.bicobico.player.*
import ink.tooru.bicobico.data.video
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VideoFormatTest {
    @Test fun flagSelectsMonoSphereRegardlessOfTitle() {
        val json = JSONObject().put("bvid","BV1Nh4y1u7ye").put("title","VR180 3D")
        assertFalse(video(json)!!.panorama)
        json.put("rights",JSONObject().put("is_360",1))
        assertEquals(VideoFormat(Projection.FULL,Packing.MONO),VideoFormat.default(video(json)!!.panorama))
    }

    @Test fun projectionsRestrictPackingAndCorrectFlatAspect() {
        assertEquals(4,VideoFormat().layouts.size)
        assertEquals(3,VideoFormat(Projection.HALF).layouts.size)
        assertEquals(5,VideoFormat(Projection.FULL).layouts.size)
        for (p in Projection.entries) for (packing in VideoFormat(p).layouts) {
            for (next in Projection.entries) {
                val mode = VideoFormat(p,packing).project(next)
                assertTrue(mode.packing in mode.layouts)
            }
        }
        assertEquals(1.5f,VideoFormat(packing = Packing.LR).aspect(3f))
        assertEquals(3f,VideoFormat(packing = Packing.HALF_LR).aspect(3f))
        assertFalse(VideoFormat(Projection.FULL,Packing.YOUTUBE).split)
    }

    @Test fun postureAndWindowPanningAreIndependent() {
        val original = ViewAngle(heading = 30f, zoom = 1.4f, separation = .02f)
        for (pose in ViewingPosture.entries) {
            val oriented = original.orient(pose)
            assertEquals(original.copy(elevation = pose.elevation), oriented)
            val preview = oriented.drag(Projection.FULL,.5f,.3f)
            assertEquals(30f,preview.heading)
            assertEquals(pose.elevation,preview.elevation)
        }
        assertEquals(listOf(0f,45f,90f,-90f),ViewingPosture.entries.map { it.elevation })
    }

    @Test fun dragWrapsOnlyOnFullSphere() {
        val view = ViewAngle()
        assertEquals(-40f,view.drag(Projection.FULL,4f,0f).yaw)
        assertEquals(-90f,view.drag(Projection.HALF,4f,0f).yaw)
        assertEquals(89f,view.drag(Projection.FULL,0f,2f).pitch)
    }
}
