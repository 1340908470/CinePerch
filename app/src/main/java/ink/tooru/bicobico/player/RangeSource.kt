package ink.tooru.bicobico.player

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import ink.tooru.bicobico.data.Bili
import okhttp3.Call
import okhttp3.Request
import java.io.Closeable
import java.io.IOException

/** Give Cypress a seekable descriptor for a single progressive MP4. The PICO URL
 * overload has no HTTP header parameter. Read only the requested blocks in memory. */
internal class RangeSource(private val url: String, private val length: Long,
                           private val onRange: ((Boolean) -> Unit)? = null) :
    ProxyFileDescriptorCallback(), Closeable {
    private val thread = HandlerThread("CinePerch-Media")
    private var file: ParcelFileDescriptor? = null
    private val blockSize = 1024 * 1024
    private var offset = -1L
    private var block = ByteArray(0)
    @Volatile private var closed = false
    @Volatile private var pending: Call? = null

    fun open(context: Context): Int = descriptor(context).also { file = it }.fd

    fun descriptor(context: Context): ParcelFileDescriptor {
        thread.start()
        try {
            val storage = context.getSystemService(StorageManager::class.java)
            return storage.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY,
                this, Handler(thread.looper))
        } catch (e: Exception) {
            thread.quitSafely()
            throw e
        }
    }

    override fun onGetSize(): Long = length
    override fun onRelease() { thread.quitSafely() }

    override fun onRead(position: Long, size: Int, data: ByteArray): Int {
        var written = 0
        while (written < size && position + written < length) {
            written += readBlock(position + written,size - written,data,written)
        }
        return written
    }

    private fun readBlock(position: Long, size: Int, data: ByteArray, dest: Int): Int {
        if (position >= length || size == 0) return 0
        try {
            if (position < offset || position >= offset + block.size) {
                val start = position / blockSize * blockSize
                val end = minOf(length, start + blockSize) - 1
                val request = Request.Builder().url(url).header("Referer", "https://www.bilibili.com/")
                    .header("User-Agent", Bili.UA).header("Range","bytes=$start-$end").build()
                val call = Bili.client.newCall(request)
                pending = call
                if (closed) throw IOException()
                call.execute().use { response ->
                    val range = response.header("Content-Range").orEmpty()
                    if (response.code != 206 || !range.startsWith("bytes $start-")) throw IOException()
                    block = response.body!!.source().readByteArray(end-start+1)
                    offset = start
                    onRange?.invoke(true)
                }
            }
            val from = (position-offset).toInt()
            val n = minOf(block.size-from, size)
            block.copyInto(data, dest, from, from+n)
            return n
        } catch (e: IOException) {
            onRange?.invoke(false)
            throw ErrnoException("read", OsConstants.EIO, e)
        } finally { pending = null }
    }

    override fun close() {
        closed = true
        pending?.cancel()
        file?.close()
        thread.quitSafely()
    }
}
