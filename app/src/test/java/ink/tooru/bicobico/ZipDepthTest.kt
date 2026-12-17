package ink.tooru.bicobico.player

import java.nio.ByteBuffer
import java.nio.FloatBuffer
import org.junit.Assert.*
import org.junit.Test

class ZipDepthTest {
    @Test fun channelsArePlanarAndAlphaIsIgnored() {
        val rgba = ByteBuffer.wrap(byteArrayOf(-1,0,0,0, 0,127,-1,-1))
        val input = FloatBuffer.allocate(6)
        val luma = ByteArray(2)
        packZipDepth(rgba, input, luma)
        assertArrayEquals(floatArrayOf(1f,0f,0f,127/255f,0f,1f), input.array(), 0f)
        assertArrayEquals(byteArrayOf(76,103), luma)
        assertEquals(0, input.position())
    }

    @Test fun alignedEdgesAreSharperWithoutAddingDepthToFlatText() {
        val side = 128
        val split = FloatArray(side*side) { if (it%side < side/2) .1f else .9f }
        val contrast = ByteArray(split.size) { if (it%side < side/2) 0 else -1 }
        fun render(z: FloatArray, light: ByteArray): List<Int> {
            val map = ByteBuffer.allocate(z.size)
            DepthStabilizer(side).update(z, light, 0, map)
            return List(side) { map[it].toInt() and 255 }
        }
        val plain = render(split, ByteArray(split.size))
        val sharp = render(split, contrast)
        // At the boundary, 8-bit quantization gives ~15 levels vs ~6.
        assertTrue(sharp[64] - sharp[63] in 14..16)
        assertTrue(plain[64] - plain[63] in 5..7)
        assertTrue(sharp.zipWithNext().all { (a,b) -> b-a in 0..16 })
        assertTrue(sharp.zip(sharp.reversed()).all { (a,b) -> a+b in 254..256 })
        assertEquals(1, render(FloatArray(split.size) { .5f }, contrast).distinct().size)
    }
}
