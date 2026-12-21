package ink.tooru.bicobico.platform

import android.view.View
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity
import com.pico.spatial.ui.platform.stub.SpatialStubActivity

class LaunchActivity : SpatialLaunchActivity() {
    // When container minimization is unavailable, hide only the decor. Calling
    // Activity.setVisible(false) makes Android reject a subsequent resume.
    internal var decorHiddenByPlayer = false
        set(value) {
            field = value
            window.decorView.visibility = if (value) View.INVISIBLE else View.VISIBLE
        }

    override fun onResume() {
        super.onResume()
        // Android can make the decor visible again after onResume returns.
        if (decorHiddenByPlayer) window.decorView.post {
            if (decorHiddenByPlayer && !isFinishing && !isDestroyed) {
                window.decorView.visibility = View.INVISIBLE
            }
        }
    }
}

class PlayerActivity : SpatialStubActivity()

class CreatorActivity : SpatialStubActivity()
class GalleryActivity : SpatialStubActivity()
