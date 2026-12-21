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
        File(directory.root,"diag-${now/3600000}.log").writeText(
            "$now HTTP 1 429 125\n$now HTTP 2 200 token=secret\n$now PLAY secret\n" +
            "$now START\n$now START https://example.com\n$now DEPTH 1 2 3\n" +
            "$now QUALITY 127 120 12 120 13 6 4001 1\n" +
            "$now CDN 1735689601000 0 2 0 1 320000 0\n" +
            "$now PLAY 1735689601000 2 0 80 1920 1080 300 2 410 3 4001 100\n" +
            "$now DEPTH 1735689601000 3 320 320 60 300 5 10 14 20 2\n")
        val failure = MediaDetail(now,"failure",12,"hev1.2.4.L183.B0",host = "upos.example.bilivideo.com")
            .failed(java.io.IOException("https://example.com?token=secret",IndexOutOfBoundsException("length=3; index=4")),"parse")
        EventJournal(directory.root).append(DiagnosticRow(now,"MEDIA",media = failure))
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
        assertEquals(12,files.size)
        assertTrue(files.getValue("cdn.csv").contains("1735689601000,0,2,0,1,320000,0"))
        assertTrue(files.getValue("01-summary.txt").contains("换线 1 次"))
        assertTrue(files.getValue("media.csv").contains(failure.csv()))
        assertTrue(files.getValue("media.csv").contains("IOException>IndexOutOfBoundsException,length=3;_index=4"))
        assertFalse(failure.copy(host = "192.168.1.1",codecString = "https://secret",decoder = "token=secret")
            .csv().let { it.contains("secret") || it.contains("192.168") })
        assertNull(DiagnosticRow.parse("$now MEDIA ${failure.csv().substringBeforeLast(',')},token=secret"))
        assertTrue(files.getValue("quality.csv").contains("127,120,12,120,13,6,4001,1"))
        assertTrue(files.getValue("01-summary.txt").contains("4K HEVC → 4K AV1 · 解码失败"))
        assertTrue(files.values.none { it.contains("secret") || it.contains("https:") })
        assertEquals(72,JSONObject(files.getValue("02-checks.json")).getInt("historyHours"))
        assertTrue(files.getValue("01-summary.txt").contains("429"))
        assertTrue(files.getValue("play.csv").contains("4001"))
        assertTrue(files.getValue("01-summary.txt").contains("P95 14 ms"))
        assertTrue(files.getValue("03-events.txt").contains("应用启动"))
    }

    @Test fun mediaDetailsKeepStreamMetadataAndRejectUntrustedText() {
        val data = JSONObject("""{"dash":{"video":[{"id":127,"baseUrl":"https://cdn/video","codecid":12,
            "codecs":"hev1.2.4.L183.B0","frame_rate":"60000/1001","bandwidth":32000000}],
            "audio":[{"baseUrl":"https://cdn/audio"}]}}""")
        val stream = dashChoices(data,127).single()
        assertEquals(59.94f,stream.fps,0.001f)
        assertEquals(32000000,stream.bitrate)
        assertEquals("hev1.2.4.L183.B0",stream.codecString)
        assertEquals(QualityReason.IO,playbackFailure(2000))
        val detail = MediaDetail(42,"format",stream.codecId,stream.codecString,stream.bitrate,stream.fps,
            10,"c2.qti.hevc.decoder",0,1,"upos-sz-mirrorcos.bilivideo.com",206)
        assertEquals(detail.csv(),MediaDetail.parse(detail.csv())?.csv())
        val error = detail.failed(java.io.IOException("token=secret\nhttps://private"),"read")
        assertEquals("",error.message)
        assertNull(MediaDetail.parse(error.csv().replace("206","206,secret")))
    }

    @Test fun deviceSamplingIsRateLimitedAndSurvivesRelaunch() {
        val journal = EventJournal(directory.root) { listOf(2100,122,65536,4,65,1) }
        listOf(0L,1L,299999L,300000L).forEach { journal.append(DiagnosticRow(1700000000000L+it,"START")) }
        val rows = EventJournal(directory.root).recent(1700000300000L)
        assertEquals(2,rows.count { it.type == "DEVICE" })
        assertTrue(DiagnosticReport(1700000300000L,emptyList(),rows).summary.alerts.any { it.name == "设备历史" })
    }
}
