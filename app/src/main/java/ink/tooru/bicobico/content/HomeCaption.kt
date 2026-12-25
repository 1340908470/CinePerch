package ink.tooru.bicobico.content

import com.pico.spatial.ui.platform.resize.CaptionBarType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Only for Home's shared-space fallback. A minimized container owns its own caption. */
internal class HomeCaption(
    private val scope: CoroutineScope,
    private val update: suspend (CaptionBarType) -> Boolean
) {
    private var pending: Job? = null

    fun setHidden(hidden: Boolean) {
        pending?.cancel()
        pending = scope.launch {
            if (!hidden) {
                // On B3110, Default stops the idle timer but leaves an already hidden
                // handle invisible. Re-entering AutomaticHide shows the native handle.
                // Give the compositor time to show it, then stop its timer again.
                update(CaptionBarType.Default)
                delay(48)
                update(CaptionBarType.AutomaticHide)
                delay(96)
            }
            val target = if (hidden) CaptionBarType.AutomaticHide else CaptionBarType.Default
            if (!update(target)) {
                delay(180)
                update(target)
            }
        }
    }

    fun dispose() {
        pending?.cancel()
    }
}
