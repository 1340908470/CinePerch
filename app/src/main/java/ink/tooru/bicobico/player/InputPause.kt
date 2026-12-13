package ink.tooru.bicobico.player

/** Only the field that interrupted playback may release it. Manual controls take precedence. */
internal class InputPause {
    private var owner: Any? = null
    val active get() = owner != null

    fun acquire(field: Any, wouldPlay: Boolean): Boolean {
        val first = !active
        if (first && !wouldPlay) return false
        owner = field
        return first
    }

    fun release(field: Any): Boolean {
        if (owner !== field) return false
        owner = null
        return true
    }

    fun cancel() { owner = null }
}
