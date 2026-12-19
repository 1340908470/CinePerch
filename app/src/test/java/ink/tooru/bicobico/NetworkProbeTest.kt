package ink.tooru.bicobico.platform

import ink.tooru.bicobico.data.DiagnosticRow
import ink.tooru.bicobico.data.Metric
import org.junit.Assert.*
import org.junit.Test

class NetworkProbeTest {
    @Test fun selectedTrackUsesPlaybackPriorityAndProbesEachUrlOnce() = kotlinx.coroutines.runBlocking {
        val data = org.json.JSONObject("""{"dash":{"video":[
            {"id":80,"codecid":12,"baseUrl":"https://a.bilivideo.com/hevc"},
            {"id":80,"codecid":7,"base_url":"https://a.bilivideo.com/avc","backup_url":["https://b.bilivideo.com/avc"]},
            {"id":80,"codecid":13,"baseUrl":"https://a.bilivideo.com/av1","backupUrl":["https://invalid.example.com/av1"]},
            {"id":64,"codecid":7,"baseUrl":"https://a.bilivideo.com/low"}],
            "audio":[{"bandwidth":123,"baseUrl":"https://a.bilivideo.com/audio","backupUrl":["https://b.bilivideo.com/audio"]}]}}""")
        val calls = mutableListOf<String>()
        val result = dashResults(data,80) {
            calls.add(it)
            if (it == "https://a.bilivideo.com/avc") 403L else 206L
        }
        assertEquals(listOf<Long>(403,206,1,80,7,206,206,403,206,206,-1,206,-7),result)
        assertEquals(6,calls.size)
        assertEquals(6,calls.distinct().size)
        val report = ProbeResult(DiagnosticRow(1,"PROBE",List(53) { -1L }+result))
        assertTrue(report.details.contains("音频轨" to "主 正常 · 备 正常"))
        assertTrue(report.details.contains("AVC" to "主 HTTP 403 · 备 正常"))
        assertTrue(report.details.none { it.second.contains("://") })
    }
    @Test fun unsupportedDashAndOldGuestProbesAreNotRelabeled() = kotlinx.coroutines.runBlocking {
        val absent = dashResults(org.json.JSONObject(),80) { error("unexpected request") }
        assertEquals(5L,absent[2])
        val old = DiagnosticRow.parse("1 PROBE "+List(55) { if (it==53) "403" else "-1" }.joinToString(" "))!!
        assertTrue(ProbeResult(old).details.any { it.first == "旧版 DASH" })
        val failure = DiagnosticRow.parse("2 TRACK 123 1 1 0 403")!!
        val checks = DiagnosticReport(3,emptyList(),listOf(failure)).summary.checks
        assertTrue(checks.any { it.value.contains("音频 · 备用 1 · 打开 · HTTP 403") })
    }
    @Test fun videoTargetsAndLatencySamples() {
        assertNotNull(videoUrl("https://cdn.bilivideo.com/media"))
        assertNull(videoUrl("https://cdn.bilivideo.com.example.org/media"))
        assertNull(videoUrl("https://user@cdn.bilivideo.com/media"))
        assertNull(videoUrl("http://cdn.bilivideo.com/media"))
        assertEquals(15L,medianMs(listOf(-4,20,10)))
        assertEquals(-1L,medianMs(emptyList()))
    }
    @Test fun preservesOldRowsAndComputesSessionQuality() {
        val old = DiagnosticRow.parse("1 PROBE "+List(30) { "0" }.joinToString(" "))!!
        assertEquals(Metric.PROBE.count,old.values.size)
        assertEquals(-1L,old.values.last())
        val sample = DiagnosticRow.parse("2 PLAY 1 1 0 64 1280 720 300 2 1000 2 0 100 456 99 1 9000")!!
        val quality = DiagnosticReport(3,emptyList(),listOf(sample)).summary.checks.first { it.name == "最近播放质量" }
        assertTrue(quality.value.contains("456 ms") && quality.value.contains("1.00%") && quality.value.contains("10.00%"))
    }
    @Test fun pingDoesNotConfuseUnavailableAndPacketLoss() {
        assertEquals(EchoStats(),pingStats("Operation not permitted"))
        assertEquals(EchoStats(0,-1,3),pingStats("3 packets transmitted, 0 received"))
        assertEquals(EchoStats(2,14,3,12,12,16,16,36),pingStats("time=12.2 ms\ntime=15,8 ms\n3 packets transmitted"))
        val sixty = pingStats((1..60).joinToString("\n") { "time=$it ms" }+"\n60 packets transmitted")
        assertEquals(EchoStats(60,31,60,1,30,57,60,10),sixty)
    }
    @Test fun onlyKnownBiliCoversWithoutQueryAreUsed() {
        val path = "/bfs/archive/"+"a".repeat(40)+".jpg"
        assertEquals("https://i0.hdslb.com$path",coverUrl("http://i0.hdslb.com$path?key=abc").toString())
        assertNull(coverUrl("https://i0.hdslb.com.example.org$path"))
        assertNull(coverUrl("https://i0.hdslb.com:8443$path"))
        assertNull(coverUrl("https://localhost$path"))
    }
    @Test fun comparesRoutesAndIncludesCurrentAndPreviousAfterRestart() {
        val data = listOf<Long>(0,0,0,18,1,0,23,-1,0,-1,-4,-1,7000,-1,-1,-1,-1,0,0,-1,0,10,-1,-1,-1,-1,-1,4,1500,2) + List(36) { -1L }
        assertEquals(Metric.PROBE.count,data.size)
        val improved = data.toMutableList().apply {
            this[0]=1; this[10]=200; this[11]=0; this[17]=500000; this[18]=500; this[19]=200
        }
        val rows = listOf(data,improved).mapIndexed { i,v -> DiagnosticRow(i.toLong(),"PROBE",v) }
        val probes = DiagnosticReport(2,emptyList(),rows).summary.probes
        assertEquals("8.00 Mbps",probes.first().speed)
        assertTrue(probes.first().success)
        assertTrue(probes.first().note.contains("ICMP"))
        assertTrue(probes.first().compare(probes.last()).contains("超时"))
        assertFalse(probes.last().success)
    }
}
