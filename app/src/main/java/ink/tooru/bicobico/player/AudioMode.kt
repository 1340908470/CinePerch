package ink.tooru.bicobico.player

internal enum class AudioMode(val label: String) {
    OFF("普通模式"), AMBIENT("头部跟踪"), OBJECT("空间音频");

    companion object {
        fun restore(value: String?, legacyEnabled: Boolean): AudioMode {
            if (value == null) return if (legacyEnabled) OBJECT else OFF
            return entries.firstOrNull { it.name == value } ?: OFF
        }
    }
}
