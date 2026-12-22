package ink.tooru.bicobico.content

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale

// Leave signed, already transformed and animated URLs alone. Gallery and sharing use the original.
private val staticImage = Regex("""https://i[0-9]+\.hdslb\.com/bfs/[^@?#]+\.(?:jpe?g|png)""", RegexOption.IGNORE_CASE)

internal fun thumbnailUrl(url: String, width: Int) =
    if (staticImage.matches(url)) "$url@${width}w.webp" else url

@Composable
internal fun ListImage(url: String, modifier: Modifier, width: Int = 640, description: String? = null,
                       animate: Boolean = true) {
    var model by remember(url,width) { mutableStateOf(thumbnailUrl(url,width)) }
    FocusImage(model,description,modifier,contentScale = ContentScale.Crop,animate = animate,
        thumbnail = description != null,
        onError = { if (model != url) model = url })
}
