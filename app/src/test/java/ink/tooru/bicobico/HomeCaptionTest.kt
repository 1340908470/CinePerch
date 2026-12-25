package ink.tooru.bicobico

import com.pico.spatial.ui.platform.resize.CaptionBarType
import com.pico.spatial.ui.platform.resize.CaptionBarType.AutomaticHide
import com.pico.spatial.ui.platform.resize.CaptionBarType.Default
import ink.tooru.bicobico.content.HomeCaption
import ink.tooru.bicobico.content.HomeWindow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class HomeCaptionTest {
    @Test fun nativeHandleIsVisibleAfterReturningEvenWhenDefaultOnlyStopsTheTimer() {
        var mode = Default
        var shown = true
        runBlocking {
            val caption = HomeCaption(this) {
                if (it == AutomaticHide && mode != it) shown = true
                mode = it
                true
            }
            val home = HomeWindow({ caption.setHidden(true); true },{ caption.setHidden(false); true })
            home.hide()
            yield()
            assertEquals(AutomaticHide,mode)
            shown = false // the system idle timer elapsed while the player was open
            assertTrue(home.restore())
            assertFalse(home.restore())
        }
        assertTrue(shown)
        assertEquals(Default,mode)
    }

    @Test fun reopeningPlayerCancelsThePendingReturnToAlwaysVisible() {
        val calls = mutableListOf<CaptionBarType>()
        runBlocking {
            val caption = HomeCaption(this) { calls.add(it) }
            caption.setHidden(false)
            yield()
            caption.setHidden(true)
        }
        assertEquals(listOf(Default,AutomaticHide),calls)
    }

    @Test fun detachingHomeDuringAnUpdateCannotChangeAnotherWindowsCaption() {
        var requests = 0
        runBlocking {
            val blocked = CompletableDeferred<Boolean>()
            val caption = HomeCaption(this) { requests++; blocked.await() }
            caption.setHidden(false)
            yield()
            caption.dispose()
            blocked.complete(true)
        }
        assertEquals(1,requests)
    }

    @Test fun finalPolicyGetsOneBoundedRetryEvenWhenAnEarlierRequestTimedOut() {
        val calls = mutableListOf<CaptionBarType>()
        runBlocking {
            val caption = HomeCaption(this) { calls.add(it); false }
            caption.setHidden(false)
        }
        assertEquals(listOf(Default,AutomaticHide,Default,Default),calls)
    }
}
