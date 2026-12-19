package ink.tooru.bicobico.player

import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.HevcConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class HevcConfigDeviceTest {
    // Run against the packaged extractor. Unmodified Media3 1.6.1 throws at HevcConfig.java:162.
    @Test fun singleLayerVpsWithReferenceDisplaySeiKeepsStereoUnset() {
        val hex = "00".repeat(21) + "0302" +
            "a00001001840010c01ffff016000000300900000030000030078959809" +
            "a7000100074e01b002b80880"
        val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val config = HevcConfig.parse(ParsableByteArray(bytes))
        assertEquals(androidx.media3.common.Format.NO_VALUE,config.stereoMode)
        assertEquals(4,config.nalUnitLengthFieldLength)
        assertEquals(1,config.initializationData.size)
    }
}
