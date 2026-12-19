package ink.tooru.bicobico.data

import java.io.File
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import ink.tooru.bicobico.platform.DiagnosticReport
import org.json.JSONObject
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
            IllegalStateException(sensitive)).forEach { log.append(DiagnosticRow(System.currentTimeMillis(),AppEvent.failure(it).name)) }
        assertEquals(listOf("SERVICE_ERROR","DNS_ERROR","TIMEOUT","LOAD_ERROR"),
            log.recent().map { it.type })
        val stored = directory.root.listFiles()!!.flatMap { it.readLines() }
        assertEquals(4, stored.size)
        assertTrue(stored.all { it.matches(Regex("""[0-9]+ [A-Z_]+""")) })
    }

    @Test fun exportRebuildsOnlyKnownRecordsAcrossRestarts() {
        File(directory.root, "events.log").writeText(
            "1735689600 START\n1735689601 START token=secret\n1735689602 https://example.com\n" +
                "1735689603 UID=123456\ninvalid PLAYER_ERROR\n9223372036854775807 START\n")
        val log = EventJournal(directory.root)
        log.append(DiagnosticRow(1735689601000L,AppEvent.FEED_APPEND.name))
        val result = EventJournal(directory.root).recent(1735689602000L)
        assertEquals(2, result.size)
        assertEquals("2025-01-01T00:00:00Z", result.first().timestamp)
        assertEquals(AppEvent.FEED_APPEND,result.last().event)
    }

    @Test fun threeDaysSurviveVolumeAndRestartWithExactCutoff() {
        val now = 1735689601234L
        val log = EventJournal(directory.root)
        log.append(DiagnosticRow(now-HISTORY_MS-3600000,"DNS_ERROR"))
        log.append(DiagnosticRow(now-HISTORY_MS-1,"TIMEOUT"))
        log.append(DiagnosticRow(now-HISTORY_MS,"START"))
        log.append(DiagnosticRow(now-48L*3600000,"HTTP",listOf(1,412,34)))
        repeat(1200) { log.append(DiagnosticRow(now-1199+it,"FEED_READY")) }
        val rows = EventJournal(directory.root).recent(now)
        assertEquals(1202,rows.size)
        assertEquals("START",rows.first().type)
        assertEquals(412L,rows[1].values[1])
        assertTrue(directory.root.listFiles()!!.none { it.readText().contains("DNS_ERROR") })
    }

    @Test fun archiveFiltersMalformedValuesAndIncludesActionableChecks() {
        val now = 1735689601000L
        File(directory.root,"diag-1.log").writeText(
            "$now HTTP 1 429 125\n$now HTTP 2 200 token=secret\n$now PLAY secret\n" +
            "$now START\n$now START https://example.com\n$now DEPTH 1 2 3\n" +
            "$now QUALITY 127 120 12 120 13 6 4001 1\n" +
            "$now PLAY 1735689601000 2 0 80 1920 1080 300 2 410 3 4001 100\n" +
            "$now DEPTH 1735689601000 3 320 320 60 300 5 10 14 20 2\n")
        val report = DiagnosticReport(now, emptyList(),EventJournal(directory.root).recent(now))
        val buffer = ByteArrayOutputStream()
        report.write(buffer)
        val files = mutableMapOf<String,String>()
        ZipInputStream(buffer.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                files[entry.name] = zip.readBytes().decodeToString()
            }
        }
        assertEquals(10,files.size)
        assertTrue(files.getValue("quality.csv").contains("127,120,12,120,13,6,4001,1"))
        assertTrue(files.getValue("01-summary.txt").contains("4K HEVC → 4K AV1 · 解码失败"))
        assertTrue(files.values.none { it.contains("secret") || it.contains("https:") })
        assertEquals(72,JSONObject(files.getValue("02-checks.json")).getInt("historyHours"))
        assertTrue(files.getValue("01-summary.txt").contains("429"))
        assertTrue(files.getValue("play.csv").contains("4001"))
        assertTrue(files.getValue("01-summary.txt").contains("P95 14 ms"))
        assertTrue(files.getValue("03-events.txt").contains("应用启动"))
    }

    @Test fun deviceSamplingIsRateLimitedAndSurvivesRelaunch() {
        val journal = EventJournal(directory.root) { listOf(2100,122,65536,4,65,1) }
        listOf(0L,1L,299999L,300000L).forEach { journal.append(DiagnosticRow(1700000000000L+it,"START")) }
        val rows = EventJournal(directory.root).recent(1700000300000L)
        assertEquals(2,rows.count { it.type == "DEVICE" })
        assertTrue(DiagnosticReport(1700000300000L,emptyList(),rows).summary.alerts.any { it.name == "设备历史" })
    }
}
