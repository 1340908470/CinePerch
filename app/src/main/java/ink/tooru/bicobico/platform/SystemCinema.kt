package ink.tooru.bicobico.platform

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.MatrixCursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import ink.tooru.bicobico.data.Stream
import ink.tooru.bicobico.player.RangeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.io.FileNotFoundException
import java.util.UUID

/** Only the OS video handler receives this one read grant. URLs and headers stay here. */
internal object SystemCinema {
    private const val MIME = "video/mp4"
    private const val CURRENT_PLAYER = "com.picoxr.videoplayer"
    private const val OPEN_WINDOW = 90_000L
    private const val REOPEN_WINDOW = 15 * 60_000L
    private val handler by lazy { Handler(Looper.getMainLooper()) }

    internal class Ticket(val uri: Uri, val stream: Stream, val name: String) {
        @Volatile var expiresAt = SystemClock.elapsedRealtime() + OPEN_WINDOW
            private set
        val firstRead = CompletableDeferred<Boolean>()
        fun onRead(success: Boolean) {
            // Players may close and reopen their descriptor when seeking well into a film.
            if (success) expiresAt = SystemClock.elapsedRealtime() + REOPEN_WINDOW
            if (!firstRead.isCompleted) firstRead.complete(success)
        }
    }
    @Volatile private var current: Ticket? = null

    private fun view(context: Context, id: String): Intent {
        val uri = Uri.Builder().scheme("content").authority(context.packageName + ".playback")
            .appendPath(id).appendPath("video.mp4").build()
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri,MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    // A firmware update may rename the player. Never fall through to a third-party default.
    private fun target(context: Context, intent: Intent): String? {
        val flags = PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY
        val matches = context.packageManager.queryIntentActivities(intent,PackageManager.ResolveInfoFlags.of(flags.toLong()))
            .mapNotNull { it.activityInfo.takeIf { a -> a.exported }?.packageName }.distinct()
        return matches.find { it == CURRENT_PLAYER } ?: matches.singleOrNull()
    }
    fun available(context: Context) = runCatching { target(context,view(context,"test")) != null }.getOrDefault(false)

    fun lookup(uri: Uri): Ticket? = current?.takeIf {
        it.uri == uri && SystemClock.elapsedRealtime() < it.expiresAt
    }

    private fun expire(context: Context, uri: Uri) {
        val ticket = current?.takeIf { it.uri == uri } ?: return
        val remaining = ticket.expiresAt - SystemClock.elapsedRealtime()
        if (remaining <= 0L) revoke(context)
        else handler.postDelayed({ expire(context,uri) },remaining)
    }

    private fun revoke(context: Context) {
        val ticket = current ?: return
        current = null
        context.revokeUriPermission(ticket.uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    suspend fun open(context: Context, stream: Stream, title: String, pause: () -> Unit): Boolean {
        if (stream.audio != null || stream.length <= 0L) return false
        val intent = view(context,UUID.randomUUID().toString())
        val pkg = target(context,intent) ?: return false
        val ticket = Ticket(requireNotNull(intent.data),stream,
            title.take(90).replace(Regex("[\\\\/\\p{Cntrl}]")," ").ifBlank { "CinePerch" }+".mp4")
        revoke(context)
        current = ticket
        var accepted = false
        try {
            pause()
            context.startActivity(intent.setPackage(pkg).putExtra(Intent.EXTRA_TITLE,ticket.name))
            // An activity starting does not imply it can read a seekable content URI.
            accepted = withTimeoutOrNull(9000L) { ticket.firstRead.await() } == true
            Log.i("CinePerch","System player read=$accepted")
            return accepted
        } finally {
            if (current === ticket) {
                if (accepted) expire(context.applicationContext,ticket.uri) else revoke(context)
            }
        }
    }
}

/** Read-only, non-exported provider. Each file handle gets its own seekable range reader. */
class CinemaProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: Uri): String? = if (SystemCinema.lookup(uri) != null) "video/mp4" else null

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): MatrixCursor? {
        val ticket = SystemCinema.lookup(uri) ?: return null
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)
        return MatrixCursor(columns).apply {
            val row = newRow()
            for (key in columns) row.add(when (key) {
                OpenableColumns.DISPLAY_NAME -> ticket.name
                OpenableColumns.SIZE -> ticket.stream.length
                "mime_type" -> "video/mp4"
                else -> null
            })
        }
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ticket = SystemCinema.lookup(uri)?.takeIf { mode == "r" } ?: throw FileNotFoundException()
        return RangeSource(ticket.stream.url,ticket.stream.length,ticket::onRead).descriptor(requireNotNull(context))
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
}
