package ink.tooru.bicobico.data

import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticsTest {
    @get:Rule val directory = TemporaryFolder()

    @Test fun exceptionDetailsNeverReachStorageOrExport() {
        val sensitive = "SESSDATA=secret; UID=123456 https://example.com/watch?token=secret\n私人消息"
        val log = EventJournal(directory.root)
        listOf(ServiceError(sensitive), UnknownHostException(sensitive), SocketTimeoutException(sensitive),
            IllegalStateException(sensitive)).forEach { log.append(AppEvent.failure(it)) }
        assertEquals(listOf("SERVICE_ERROR","DNS_ERROR","TIMEOUT","LOAD_ERROR"),
            log.recent().map { it.split("  ")[1] })
        val stored = File(directory.root, "events.log").readLines()
        assertEquals(4, stored.size)
        assertTrue(stored.all { it.matches(Regex("""[0-9]+ [A-Z_]+""")) })
    }

    @Test fun exportRebuildsOnlyKnownRecordsAcrossRestarts() {
        File(directory.root, "events.log").writeText(
            "1735689600 START\n1735689601 START token=secret\n1735689602 https://example.com\n" +
                "1735689603 UID=123456\ninvalid PLAYER_ERROR\n9223372036854775807 START\n")
        val log = EventJournal(directory.root)
        log.append(AppEvent.FEED_APPEND)
        val result = EventJournal(directory.root).recent()
        assertEquals(2, result.size)
        assertEquals("2025-01-01T00:00:00Z  START  应用启动", result.first())
        assertTrue(result.last().endsWith("FEED_APPEND  动态翻页成功"))
    }

    @Test fun rotationKeepsTheLastTwoFilesInOrderAndCapsTheExport() {
        val log = EventJournal(directory.root, maxBytes = 1)
        listOf(AppEvent.START, AppEvent.PLAYER_NATIVE, AppEvent.PLAYER_READY, AppEvent.PLAYER_ERROR)
            .forEach(log::append)
        assertEquals(listOf("PLAYER_READY","PLAYER_ERROR"), log.recent().map { it.split("  ")[1] })
        val regular = EventJournal(directory.root)
        repeat(300) { regular.append(AppEvent.FEED_READY) }
        assertEquals(300, regular.recent().size)
        assertTrue(regular.recent().all { "FEED_READY" in it })
    }
}
