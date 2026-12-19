package ink.tooru.bicobico.data

import ink.tooru.bicobico.content.BulletArchive
import ink.tooru.bicobico.content.fetchWithRetry
import kotlinx.coroutines.*
import okio.Buffer
import okio.GzipSink
import okio.buffer
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class MobileDanmakuTest {
    @Test fun requestUsesOneBasedSegmentsAndVarints() {
        assertArrayEquals(byteArrayOf(0,0,0,0,7,16,-84,2,24,1,32,5),mobileSegmentRequest(300,5))
        assertThrows(IllegalArgumentException::class.java) { mobileSegmentRequest(1,0) }
    }

    @Test fun plainCompressedAndEmptyReplies() {
        val msg = byteArrayOf(10,3,58,1,65)
        fun frame(flag: Int, data: ByteArray) = Buffer().writeByte(flag).writeInt(data.size).write(data)
        val compressed = Buffer()
        GzipSink(compressed).buffer().use { it.write(msg) }
        val expected = listOf(Bullet(0,"A"))
        assertEquals(expected,decodeMobileSegment(frame(0,msg),null))
        assertEquals(expected,decodeMobileSegment(frame(1,compressed.readByteArray()),"gzip"))
        assertTrue(decodeMobileSegment(frame(0,byteArrayOf()),null).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { decodeMobileSegment(frame(0,msg).writeByte(0),null) }
    }

    @Test fun retriesOnlyTransportFailuresTwice() = runBlocking {
        val waits = mutableListOf<Long>()
        var calls = 0
        fetchWithRetry({ waits.add(it) }) {
            if (++calls < 3) throw IOException()
            emptyList()
        }
        assertEquals(listOf(500L,1000L),waits)
        val error = runCatching {
            fetchWithRetry({ fail() }) { throw ServiceError("gRPC 8") }
        }.exceptionOrNull()
        assertTrue(error is ServiceError)
    }

    @Test fun failedOrCancelledSegmentDoesNotBlockSeekingOrRetry() = runBlocking {
        val archive = BulletArchive()
        archive.current = 5
        runCatching { archive.load(5) { throw ServiceError("HTTP 503") } }
        assertTrue(archive.failed)
        archive.current = 7
        archive.load(7) { listOf(Bullet(2160000,"seven")) }
        assertFalse(archive.failed)
        archive.load(7) { error("cached segment requested again") }
        val loading = launch(start = CoroutineStart.UNDISPATCHED) { archive.load(5) { awaitCancellation() } }
        loading.cancelAndJoin()
        assertFalse(archive.hasSegment(5))
        archive.load(5) { listOf(Bullet(1440000,"five")) }
        assertEquals(listOf("five","seven"),archive.items.map { it.text })
        assertEquals(2,archive.loaded)
        archive.load(1) { emptyList() }
        archive.load(1) { error("empty segment requested again") }
    }
}
