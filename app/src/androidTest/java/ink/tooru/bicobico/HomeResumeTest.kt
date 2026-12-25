package ink.tooru.bicobico

import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import ink.tooru.bicobico.content.HomeNavigation
import ink.tooru.bicobico.content.HomeWindow
import ink.tooru.bicobico.platform.LaunchActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeResumeTest {
    @Test fun playerRestoresExistingHomeOnceAfterTheaterStopAndResume() {
        // Keep the same navigation instance across a system theater transition.
        // Only the PICO minimize/restore calls are replaced with counters.
        val navigation = HomeNavigation()
        var hides = 0
        var restores = 0
        val window = HomeWindow(minimize = { ++hides == 1 }, show = { ++restores == 1 },
            restoreContainer = { error("The existing Home window should handle restore") })
        navigation.attachHome(window)
        ActivityScenario.launch(LaunchActivity::class.java).use { home ->
            home.onActivity { window.hide() }
            home.moveToState(Lifecycle.State.CREATED)
            home.moveToState(Lifecycle.State.RESUMED)
            home.onActivity {
                assertTrue(window.hiddenByPlayerNow)
                assertTrue(navigation.homeHidden)
                window.hide()
                assertEquals(1, hides)
                assertTrue(navigation.restoreOrLaunch(it))
                assertFalse(window.hiddenByPlayerNow)
                assertFalse(navigation.homeHidden)
                assertFalse(navigation.restoreOrLaunch(it))
                assertFalse(window.restore())
                assertEquals(1, restores)
            }
        }
    }
}
