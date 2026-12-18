package ink.tooru.bicobico.player

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.DataInputStream

class DepthBudgetTest {
    @Test fun switchingPowerKeepsSizeAndRespectsThermalAndCpuOverrides() {
        val b = DepthBudget()
        b.configure(30f,16f/9)
        assertEquals(DepthPower.BURST,b.current.power)
        repeat(29) { b.record(50) }
        b.setPerformance(false)
        b.record(50)
        assertEquals(DepthProfile(576,320,power=DepthPower.BALANCED),b.current)
        b.configure(24f,9f/16)
        assertEquals(DepthProfile(320,576,power=DepthPower.BALANCED),b.current)
        b.setPerformance(true)
        assertEquals(DepthPower.SUSTAINED,b.current.power)
        b.thermal(2,1000)
        b.setPerformance(false)
        b.setPerformance(true)
        assertEquals(DepthPower.BALANCED,b.current.power)
        b.fallback()
        b.setPerformance(false)
        assertEquals(DepthProfile.cpu,b.current)
    }

    @Test fun choosesByFrameRateOrientationAndSustainedLoad() {
        val budget = DepthBudget()
        budget.configure(30f,16f/9)
        assertEquals(DepthProfile(576,320,power=DepthPower.BURST),budget.current)
        budget.configure(24f,16f/9)
        assertEquals(DepthProfile(576,320,power=DepthPower.BURST),budget.current)
        repeat(30) { budget.record(50) }
        assertEquals(DepthProfile(448,256),budget.current)
        repeat(120) { budget.record(9) }
        assertEquals(DepthProfile(448,256),budget.current)
        repeat(600) { budget.record(9) }
        assertEquals(DepthProfile(576,320,power=DepthPower.BURST),budget.current)
        budget.configure(60f,9f/16)
        assertEquals(DepthProfile(256,256),budget.current)
        budget.configure(30f,9f/16)
        assertEquals(DepthProfile(256,448,power=DepthPower.BURST),budget.current)
        budget.configure(24f,9f/16)
        assertEquals(DepthProfile(320,576),budget.current)
        budget.configure(12f,16f/9)
        assertEquals(DepthProfile(896,512),budget.current)
        budget.fallback()
        budget.configure(24f,1f)
        repeat(900) { budget.record(1) }
        assertEquals(DepthProfile.cpu,budget.current)
    }

    @Test fun thermalLimitsSurviveFpsChangesAndRecoverSlowly() {
        val b = DepthBudget()
        b.configure(24f,1.78f)
        b.thermal(2,1000)
        assertEquals(DepthProfile(448,256,power=DepthPower.BALANCED),b.current)
        b.thermal(3,2000)
        b.configure(12f,1.78f)
        repeat(200) { b.record(1) }
        assertEquals(DepthProfile(256,256,power=DepthPower.BALANCED),b.current)
        assertEquals(125L,b.minIntervalMs)
        b.thermal(4,3000)
        assertTrue(b.suspended)
        b.thermal(1,4000)
        b.thermal(1,33000)
        assertTrue(b.suspended)
        b.thermal(1,34000)
        assertFalse(b.suspended)
        repeat(120) { b.record(5) }
        assertEquals(DepthProfile(320,320),b.current)
    }

    @Test fun p95DetectsRepeatedMissesWithoutReactingToOneSpike() {
        val b = DepthBudget()
        b.configure(30f,1.78f)
        repeat(29) { b.record(20) }
        b.record(500)
        assertEquals(DepthProfile(576,320,power=DepthPower.BURST),b.current)
        repeat(28) { b.record(20) }
        repeat(2) { b.record(40) }
        assertEquals(DepthProfile(448,256),b.current)
    }

    @Test fun highFrameRatesUseMinimumSizeAndPhotosFavorDetail() {
        for (fps in listOf(60f,90f,120f)) {
            val b=DepthBudget()
            b.configure(fps,1.78f)
            assertEquals(DepthProfile(256,256),b.current)
        }
        assertEquals(DepthProfile(896,512,power=DepthPower.BALANCED),DepthProfile.photo(1.78f))
        assertEquals(DepthProfile(512,896,power=DepthPower.BURST),DepthProfile.photo(.56f))
        assertEquals(DepthProfile(768,768,power=DepthPower.BURST),DepthProfile.photo(1f))
    }

    @Test fun squareVideoUsesSustainedLatencyBudget() {
        val b = DepthBudget()
        b.configure(30f,1f)
        assertEquals(DepthProfile(384,384,power=DepthPower.BURST),b.current)
        b.configure(24f,1f)
        assertEquals(DepthProfile(448,448,power=DepthPower.BURST),b.current)
    }

    @Test fun packagedGraphsReconstructWithExpectedDigest() {
        val assets = File("src/main/assets")
        val base = File(assets,"zipdepth.onnx").readBytes()
        val sizes = mutableSetOf<DepthProfile>()
        for (aspect in listOf(1f,16f/9,9f/16)) {
            sizes += DepthProfile.photo(aspect)
            for (fps in listOf(8f,12f,16f,20f,24f,30f,32f,35f,45f,60f,75f,120f)) {
                val b = DepthBudget()
                b.configure(fps,aspect)
                sizes += b.current
            }
        }
        assertEquals(14,sizes.distinctBy { it.width to it.height }.size)
        for (p in sizes) {
            val file = File(assets,"zipdepth/${p.width}x${p.height}.bin")
            DataInputStream(file.inputStream().buffered()).use { unpackDepthGraph(base,it) }
        }
    }
}
