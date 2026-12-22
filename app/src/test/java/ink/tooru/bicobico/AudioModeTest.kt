package ink.tooru.bicobico

import androidx.media3.common.C
import ink.tooru.bicobico.player.AudioMode
import org.junit.Assert.assertEquals
import org.junit.Test

class AudioModeTest {
    @Test fun onlyOrdinaryPlaybackDisablesSystemSpatialization() {
        assertEquals(C.SPATIALIZATION_BEHAVIOR_NEVER, AudioMode.OFF.audioAttributes.spatializationBehavior)
        assertEquals(C.SPATIALIZATION_BEHAVIOR_AUTO, AudioMode.AMBIENT.audioAttributes.spatializationBehavior)
        assertEquals(C.SPATIALIZATION_BEHAVIOR_AUTO, AudioMode.OBJECT.audioAttributes.spatializationBehavior)
    }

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
