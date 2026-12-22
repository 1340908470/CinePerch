package ink.tooru.bicobico.player

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C

internal enum class AudioMode(val label: String) {
    OFF("普通模式"), AMBIENT("头部跟踪"), OBJECT("空间音频");

    // Skipping the PICO panel binding alone still allows Android to spatialize the track.
    val audioAttributes: AudioAttributes
        get() = if (this == OFF) AudioAttributes.Builder()
            .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_NEVER)
            .build() else AudioAttributes.DEFAULT

    companion object {
        fun restore(value: String?, legacyEnabled: Boolean): AudioMode {
            if (value == null) return if (legacyEnabled) OBJECT else OFF
            return entries.firstOrNull { it.name == value } ?: OFF
        }
    }
}
