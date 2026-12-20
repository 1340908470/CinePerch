package ink.tooru.bicobico.content

import org.junit.Assert.*
import org.junit.Test
import ink.tooru.bicobico.data.Bullet

class VideoTimeTest {
    @Test fun movingTimeLinkUsesThePressPositionAndPrefersExactHits() {
        val point = androidx.compose.ui.geometry.Offset(80f,30f)
        val label = androidx.compose.ui.geometry.Rect(40f,20f,82f,42f)
        assertEquals(0f,bulletHitDistance(label,point,6f),0f)
        assertEquals(9f,bulletHitDistance(label.translate(-5f,0f),point,6f),0f)
        assertTrue(bulletHitDistance(label.translate(-20f,0f),point,6f).isInfinite())
        assertTrue(bulletHitDistance(label.translate(0f,18f),point,6f).isInfinite())
    }

    @Test fun spatialPlanesAreStableAcrossSegmentsAndIncludeLocallyPostedBullets() {
        assertEquals(listOf(12,36,60),bulletDepthsDp)
        val keys = listOf(0L,1L,2L,3L,4L,5L)
        assertEquals(listOf(0,1,2,0,1,2),keys.map { bulletPlane(it,true) })
        assertEquals(keys.map { bulletPlane(it,true) },keys.map { bulletPlane((5L shl 32) + it,true) })
        assertEquals(setOf(0,1,2),(-3L..-1L).map { bulletPlane(it,true) }.toSet())
        assertTrue(keys.all { bulletPlane(it,false) == 0 })
        assertTrue(keys.all { bulletPlane(it,false,linked = true) == 0 })
        assertTrue(keys.all { bulletDepthsDp[bulletPlane(it,true,linked = true)] == bulletDepthsDp.max() })
    }

    @Test fun updateMembershipOnlyOnEntryOrFullExit() {
        val data = listOf(100L,100L,110L,500L).map { Bullet(it,"test") }
        assertEquals(110L,nextBulletChange(data,0,100,50))
        assertEquals(150L,nextBulletChange(data,0,110,50))
        assertEquals(160L,nextBulletChange(data,2,150,50))
    }

    @Test fun longerBulletCannotCatchUpAndDisappearMidFlight() {
        // 1s behind a short message, the long one fits at entry but catches up by 3s.
        val first = Bullet(0,"first")
        fun lane(start: Long, leader: Float, next: Float) =
            bulletLane(Bullet(start,"next"),next,1000f,20f,7500,arrayOf(first),floatArrayOf(leader))
        assertEquals(-1,lane(1000,80f,600f))
        assertEquals(-1,lane(1000,600f,80f))
        assertEquals(0,lane(3000,80f,600f))
        assertEquals(0,lane(1000,80f,80f))
        assertEquals(1,bulletLane(Bullet(1000,"next"),600f,1000f,20f,7500,
            arrayOf(first,null),floatArrayOf(80f,0f)))
    }

    @Test fun pollingJitterDoesNotJumpOrReverseScrolling() {
        val timer = BulletClock(0,0)
        var last = 0L
        for (t in 16L..960L step 16L) {
            val sample = when {
                t >= 720 -> 720L
                t >= 480 -> 510L
                t >= 240 -> 210L
                else -> 0L
            }
            val now = timer.advance(t,sample,1f)
            assertTrue(now - last in 14L..18L)
            last = now
        }
    }

    @Test fun clockTracksSpeedAndStopsWhenSamplesStall() {
        val timer = BulletClock(5000,100)
        assertEquals(5960L,timer.advance(580,5000,2f))
        assertEquals(6200L,timer.advance(800,5000,2f))
        assertEquals(6200L,timer.advance(1400,5000,2f))
        assertEquals(6200L,timer.advance(1416,5100,2f))
    }
    @Test fun clockCatchesUpToARefreshWithoutAVisiblePause() {
        val timer = BulletClock(0,0)
        var previous = 0L
        for (t in 16L..240L step 16L) {
            val sample = if (t >= 96L) 120L else 0L
            val now = timer.advance(t,sample,1f)
            assertTrue(now >= previous)
            if (t >= 112L) assertTrue(now - previous >= 12L)
            previous = now
        }
    }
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
