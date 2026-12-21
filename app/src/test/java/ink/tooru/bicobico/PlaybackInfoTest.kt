package ink.tooru.bicobico.player

import ink.tooru.bicobico.data.Clip
import ink.tooru.bicobico.data.Stream
import org.junit.Assert.*
import org.junit.Test

class PlaybackInfoTest {
    private val clip = Clip("测试视频","作者","https://example.org/cover",bvid = "BV123",cid = 1234)
    private val stream = Stream("https://example.org/video?token=private",120,listOf(120,80),0,
        audio = "https://example.org/audio?sign=private",width = 3840,height = 2160,
        videoBackup = listOf("https://example.org/backup"),codecId = 12,codecString = "hvc1.1.6",
        bitrate = 12_500_000,fps = 59.94f)
    private val stats = PlaybackStats("ExoPlayer","播放中",65000,3661000,1.5f,0.75f,"普通模式",
        firstFrameMs = 851,bufferedMs = 4250,rendered = 120,dropped = 0,
        videoDecoder = "c2.qti.hevc.decoder",audioDecoder = "c2.android.aac.decoder")

    @Test fun copyMatchesVisibleRowsAndOmitsMediaAddresses() {
        val sections = playbackInfo(clip,clip.title,127,stream,stats,"硬件解码")
        val text = sections.clipboardText()
        sections.flatMap { it.rows }.forEach { (label,value) -> assertTrue(text.contains("$label　$value")) }
        for (value in listOf("实际画质　4K","偏好画质　8K","3840 × 2160","HEVC / H.265","59.94 fps",
            "12.5 Mbps","硬件解码","01:05 / 1:01:01","75%","4.25 秒","掉帧　0 帧","BV123","1234"))
            assertTrue(value,text.contains(value))
        assertFalse(text.contains("example.org"))
        assertFalse(text.contains("private"))
    }

    @Test fun liveUsesLiveQualityAndOmitsUnknownStats() {
        val live = Clip("直播","","",room = 5678)
        val source = Stream("https://example.org/live",80,listOf(80),0)
        val text = playbackInfo(live,live.title,10000,source,stats.copy(rendered = null,dropped = null),null).clipboardText()
        assertTrue(text.contains("实际画质　流畅"))
        assertTrue(text.contains("偏好画质　原画"))
        assertTrue(text.contains("直播间　5678"))
        for (key in listOf("播放进度","播放倍速","掉帧","分辨率","视频码率","BV 号")) assertFalse(text.contains(key))
    }

    @Test fun copiedNetworkStatsContainBothTracksAndNoAddresses() {
        val network = stats.copy(
            videoLine = RouteStats("备用 1 · 腾讯云",16_000_000,2,RouteReason.SLOW),
            audioLine = RouteStats("主线 · B 站",-1,0,RouteReason.OPEN),
            bufferCount = 6,bufferMs = 187717)
        val text = playbackInfo(clip,clip.title,120,stream,network,null).clipboardText()
        for (item in listOf("视频线路　备用 1 · 腾讯云","视频下载速度　2 MB/s","视频换线　2 次 · 下载过慢",
                "音频下载速度　暂无采样","缓冲次数　6 次","累计缓冲　187.72 秒")) assertTrue(item,text.contains(item))
        assertFalse(text.contains("private"))
        assertFalse(text.contains("https://"))
    }

    @Test fun loadingAndPlayerChangesDoNotLeakOldTrackValues() {
        val pending = playbackInfo(clip,clip.title,127,null,null,null).clipboardText()
        assertTrue(pending.contains("等待片源"))
        assertFalse(pending.contains("实际画质"))
        val decoded = playbackInfo(clip,clip.title,127,stream,stats.copy(width = 3840,height = 1606),null)
        assertTrue(decoded.clipboardText().contains("3840 × 1606"))
        assertFalse(decoded.clipboardText().contains("3840 × 2160"))
    }
}
