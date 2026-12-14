package ink.tooru.bicobico.content

import org.junit.Assert.*
import org.junit.Test
import ink.tooru.bicobico.data.Bullet

class VideoTimeTest {
    @Test fun frameLoopSleepsInGapsAndRestartsOnSeek() {
        val batch = listOf(100L,100L,110L,500L).map { Bullet(it,"弹幕") }
        assertEquals(-1,firstVisibleBullet(emptyList(),100,50))
        assertEquals(-1,firstVisibleBullet(batch,99,50))
        assertEquals(0,firstVisibleBullet(batch,100,50))
        assertEquals(2,firstVisibleBullet(batch,150,50))
        assertEquals(-1,firstVisibleBullet(batch,160,50))
        assertEquals(3,firstVisibleBullet(batch,500,50))
        assertEquals(-1,firstVisibleBullet(batch,550,50))
        assertEquals(0,firstVisibleBullet(batch,120,50))
    }

    @Test fun rollingBulletsOnlyLinkCompleteVisibleTimes() {
        val prefix = "字".repeat(OVERLAY_LENGTH - 5)
        assertTrue(overlayTimes(prefix + "00:01:02",90000).isEmpty())
        assertTrue(overlayTimes(prefix + "00:012",90000).isEmpty())
        assertEquals(1000L,overlayTimes(prefix + "00：01",1000).single().millis)
        assertEquals(listOf(20000L,45000L),overlayTimes("回看00：20，00:00:45 结束 00:61 01:30",60000).map { it.millis })
        assertTrue(overlayTimes("直播 00:00",0).isEmpty())
    }
    @Test fun keepsOriginalLabelsAndPositions() {
        val text = "开头：00:00，精彩00：30！01:02：03 和 01：02：03，回看00:30。"
        val times = videoTimes(text,3723000)
        assertEquals(listOf("00:00","00：30","01:02：03","01：02：03","00:30"), times.map { text.substring(it.range) })
        assertEquals(listOf(0L,30000L,3723000L,3723000L,30000L),times.map { it.millis })
    }

    @Test fun rejectsBadFieldsWithoutExtractingShorterFragments() {
        for (text in listOf("0:01","01:1","1：02：03","001:23","12:345","12:60","60:00",
            "01:60:25","01:01:60","09:00:00:03","12：34：5","00::24","01:02.03",
            "12.34:55","a12:00","12:30b","12:34：：56","12:3:45")) {
            assertTrue(text,videoTimes(text,Long.MAX_VALUE).isEmpty())
        }
    }

    @Test fun boundsAreInclusiveAndRequireKnownDuration() {
        assertTrue(videoTimes("00:00",0).isEmpty())
        assertTrue(videoTimes("00:00",-1).isEmpty())
        assertTrue(videoTimes("01:00",59999).isEmpty())
        assertEquals(60000L,videoTimes("01:00",60000).single().millis)
        assertEquals(listOf(1000L,59000L),videoTimes("00:01 01:00 00：59",59999).map { it.millis })
    }
}
