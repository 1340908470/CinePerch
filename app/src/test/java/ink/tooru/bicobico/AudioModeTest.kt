package ink.tooru.bicobico

import ink.tooru.bicobico.player.AudioMode
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioModeTest {
    @Test fun migrateLegacySwitch() {
        assertEquals(AudioMode.OFF, AudioMode.restore(null, false))
        assertEquals(AudioMode.OBJECT, AudioMode.restore(null, true))
    }

    @Test fun savedModeTakesPriorityAndUnknownValuesDisableProcessing() {
        for (mode in AudioMode.entries) {
            assertEquals(mode, AudioMode.restore(mode.name, mode != AudioMode.OBJECT))
        }
        assertEquals(AudioMode.OFF, AudioMode.restore("unknown", true))
    }
}
