package ink.tooru.bicobico

import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import ink.tooru.bicobico.platform.LaunchActivity
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeResumeTest {
    @Test fun hiddenHomeSurvivesTheaterStopAndResume() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        ActivityScenario.launch(LaunchActivity::class.java).use { home ->
            home.onActivity {
                it.decorHiddenByPlayer = true
                assertEquals(View.INVISIBLE, it.window.decorView.visibility)
                // PICO keeps adjacent activities resumed. Replay the callbacks
                // recorded during a system theater transition on the headset.
                instrumentation.callActivityOnPause(it)
                instrumentation.callActivityOnStop(it)
                instrumentation.callActivityOnRestart(it)
                instrumentation.callActivityOnStart(it)
                instrumentation.callActivityOnResume(it)
                it.window.decorView.visibility = View.VISIBLE
            }
            instrumentation.waitForIdleSync()
            home.onActivity {
                assertEquals(View.INVISIBLE, it.window.decorView.visibility)
                it.decorHiddenByPlayer = false
                assertEquals(View.VISIBLE, it.window.decorView.visibility)
            }
        }
    }
}
