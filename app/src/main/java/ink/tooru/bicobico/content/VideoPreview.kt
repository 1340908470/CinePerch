package ink.tooru.bicobico.content

import androidx.compose.runtime.mutableStateOf
import ink.tooru.bicobico.data.*
import kotlinx.coroutines.*

internal class VideoPreview(scope: CoroutineScope, val source: Clip, load: suspend (Clip) -> Detail) {
    private var detail: Detail? = null
    private val job = scope.launch {
        try {
            detail = load(source)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The foreground load will retry normally.
        }
    }
    val aspect get() = detail?.clip?.videoAspect
    suspend fun await(): Detail? {
        job.join()
        return detail
    }
    fun cancel() = job.cancel()
}

// Hand slow requests to the player without repeating the lookup.
internal class SingleOpener {
    private var pending: Job? = null
    val loading = mutableStateOf<String?>(null)

    fun cancel() {
        pending?.cancel()
        pending = null
        loading.value = null
    }

    fun open(scope: CoroutineScope, clip: Clip, load: suspend (Clip) -> Detail = Bili::details,
             ready: (VideoPreview?) -> Unit) {
        cancel()
        if (clip.live || clip.videoAspect != null) {
            ready(null)
            return
        }
        loading.value = clip.key
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val preview = VideoPreview(this,clip,load)
                // Home already determines the canvas. Coalesce rapid selections without
                // waiting on a slow detail request before opening the player.
                withTimeoutOrNull(140) { preview.await() }
                ensureActive()
                pending = null
                loading.value = null
                ready(preview)
            } finally {
                if (pending === coroutineContext.job) {
                    pending = null
                    loading.value = null
                }
            }
        }
        pending = job
        job.start()
    }
}
