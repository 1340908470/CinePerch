package ink.tooru.bicobico.content

import android.app.ActivityManager
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect

private val titleWhitespace = Regex("""[\s\p{Cc}]+""")

internal fun windowName(role: String, detail: String = ""): String {
    val value = detail.replace(titleWhitespace," ").trim()
    return when {
        value.isEmpty() -> role
        value.codePointCount(0,value.length) <= 64 -> "$role · $value"
        else -> "$role · " + value.substring(0,value.offsetByCodePoints(0,63)) + "…"
    }
}

internal tailrec fun Context.hostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.hostActivity()
    else -> null
}

// Keep both the platform window title and the Android task switcher label up to
// date. Each window owns its activity, including when several profiles are open.
@Composable
internal fun WindowName(role: String, detail: String = "") {
    val activity = LocalView.current.context.hostActivity() ?: LocalContext.current.hostActivity() ?: return
    val name = windowName(role,detail)
    LaunchedEffect(activity,name) {
        activity.title = name
        activity.window.setTitle(name)
        activity.setTaskDescription(ActivityManager.TaskDescription.Builder().setLabel(name).build())
    }
}
