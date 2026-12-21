package ink.tooru.bicobico.player

import ink.tooru.bicobico.data.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.EOFException

class CdnPlaybackTest {
    @Test fun orderedByMirrorThenRecentPerformanceOnThisNetworkOnly() {
        val hosts = listOf("192.0.2.1","cn-other.bilivideo.com","upos-sz-mirrorcos.bilivideo.com","x.mcdn.bilivideo.cn")
        val history = CdnHistory()
        fun first(network: Long, time: Long) = history.rank(network,hosts,2_000_000,time).first()
        assertEquals(2,first(1,0))
        history.record(1,hosts[1],6_000_000,false,100)
        assertEquals(1,first(1,200))
        assertEquals(2,first(2,200))
        history.record(1,hosts[1],0,true,300)
        assertEquals(2,first(1,500))
        history.record(1,hosts[2],0,true,600)
        assertEquals(0,first(1,700))
        assertEquals(2,first(1,121000))
        assertEquals("主线 · 直连",cdnLabel(0,"192.0.2.1"))
    }

    @Test fun manualAndAutomaticOrderAreIndependentAndRetryCanEscapeAPinnedRoute() {
        val track = newTrack(CDN_AUTO)
        assertEquals(listOf(1,0),track.order())
        assertEquals(0,newTrack(CDN_ORIGINAL).order().first())
        assertEquals(1,newTrack(1).order().first())
        track.opened(1,RouteReason.OPEN)
        track.routes.failed(1,2)
        val next = track.routes.open(2,order=track.order()) { FakeInput(it,0) }
        assertEquals(0,next.index)
    }

    @Test fun speedThresholdIncludesPlaybackRateAndCooldown() {
        val policy = SlowRoutePolicy()
        val low = BufferHealth(true,6500,null,2f)
        fun check(time: Long, health: BufferHealth = low) = policy.check(time,health,3_000_000,2_000_000)
        assertNull(check(0,low.copy(speed=1f)))
        assertNull(check(100,low))
        assertNull(check(3000))
        assertEquals(RouteReason.SLOW,check(3100))
        policy.probed(3100,true)
        val stalled = low.copy(bufferedMs=0,waitingSince=3000)
        assertNull(check(7000,stalled))
        assertNull(check(11200,stalled.copy(active=false)))
        assertNull(check(11200,stalled.copy(bufferedMs=16000)))
        assertEquals(RouteReason.STALL,check(11200,stalled))
        assertNull(SlowRoutePolicy().check(4000,stalled,0,0))
        assertEquals(RouteReason.STALL,SlowRoutePolicy().check(5000,stalled,0,0))
    }

    @Test fun rejectsMalformedOrShiftedRanges() {
        assertEquals(500L,rangeTotal(206,"bytes 20-499/500",20,480))
        assertEquals(-1L,rangeTotal(206,"bytes 21-499/500",20,479))
        assertEquals(-1L,rangeTotal(206,"bytes 20-499/500",20,490))
        assertEquals(-1L,rangeTotal(200,null,20,480))
        assertEquals(-1L,rangeTotal(206,"bytes 0-500/500",0,501))
        assertEquals(-1L,rangeTotal(206,"bytes 0-499/*",0,500))
    }

    private val content = ByteArray(520_681) { (it * 71 + it / 113).toByte() }

    private inner class FakeInput(override val index: Int, start: Long, val data: ByteArray = content) : RangeInput {
        var cursor = start.toInt()
        override val total = data.size.toLong()
        override val length = total - start
        var closed = false
        override fun read(out: ByteArray, offset: Int, length: Int): Int {
            check(!closed)
            val n = minOf(length,data.size-cursor)
            if (n == 0) return -1
            data.copyInto(out,offset,cursor,cursor+n)
            cursor += n
            return n
        }
        override fun close() { check(!closed); closed = true }
    }

    private fun newTrack(mode: Int = CDN_AUTO) = CdnTrack(
        listOf("https://x.mcdn.bilivideo.cn/movie","https://upos-sz-mirrorcos.bilivideo.com/movie"),
        TrackRoutes(),false,3_000_000,mode,1L,CdnHistory()) { _,_,_,_,_ -> }

    private inner class Run(val replacement: ByteArray = content) {
        val track = newTrack()
        val primary = FakeInput(0,12345)
        var backup: FakeInput? = null
        var job: (() -> Unit)? = null
        val received = ByteArrayOutputStream()
        val scratch = ByteArray(4111)
        val reader = CdnReader(track,primary,12345,
            open = { index,offset -> FakeInput(index,offset,replacement).also { backup = it } },
            switched = {}, clock = { 4000L }, launch = { job = it })
        init {
            track.opened(0,RouteReason.OPEN)
            track.health = BufferHealth(true,0,0)
            repeat(4) { read() }
            assertNotNull(job)
        }
        fun read(): Int {
            val n = reader.read(scratch,7,4095)
            if (n > 0) received.write(scratch,7,n)
            return n
        }
        fun finish() {
            job!!()
            while (read() >= 0) {}
            assertArrayEquals(content.copyOfRange(12345,content.size),received.toByteArray())
            reader.close()
            assertTrue(primary.closed)
            assertTrue(backup!!.closed)
        }
    }

    @Test fun slowConnectionContinuesDuringProbeAndHandoffHasNoMissingOrRepeatedBytes() {
        val run = Run()
        run.finish()
        assertEquals(1,run.track.stats()!!.switches)
        assertEquals(RouteReason.STALL,run.track.stats()!!.reason)
    }

    @Test fun wrongContentWrongSizeAndRecoveredBufferStayOnOriginal() {
        val different = ByteArray(content.size) { 99 }
        for (run in listOf(Run(different),Run(content.copyOf(content.size-1)),Run())) {
            if (run.replacement === content) run.track.health = BufferHealth(true,20000)
            run.finish()
            assertEquals(0,run.track.stats()!!.switches)
        }
    }

    @Test fun seekDisposesPendingAndCompletedProbes() {
        for (complete in listOf(true,false)) {
            val run = Run()
            if (complete) run.job!!()
            run.reader.close()
            if (!complete) run.job!!()
            assertTrue(run.primary.closed)
            assertTrue(run.backup?.closed != false)
            assertEquals(0,run.track.stats()!!.switches)
        }
    }

    @Test(expected = EOFException::class) fun prematureEofTriggersRetry() {
        val input = FakeInput(0,0)
        input.cursor = content.size
        CdnReader(newTrack(),input,0,{ _,_ -> error("unexpected") },{}).use {
            it.read(ByteArray(32),0,32)
        }
    }

    @Test fun sustainedSlowReadsProbeWithoutAnIOExceptionAndRejectSlowerAlternatives() {
        for (fast in listOf(true,false)) {
            var now = 30_000L
            val track = newTrack()
            track.opened(0,RouteReason.OPEN)
            track.health = BufferHealth(true,5000)
            val primary = FakeInput(0,0)
            val slow = object : RangeInput by primary {
                override fun read(out: ByteArray, offset: Int, length: Int): Int {
                    now += 500
                    return primary.read(out,offset,length)
                }
            }
            val received = ByteArrayOutputStream()
            val block = ByteArray(4096)
            var probes = 0
            CdnReader(track,slow,0,open = { index,offset ->
                probes++
                if (fast) FakeInput(index,offset) else {
                    val line = FakeInput(index,offset)
                    object : RangeInput by line {
                        override fun read(out: ByteArray, offset: Int, length: Int): Int {
                            now += 1000
                            return line.read(out,offset,minOf(length,3500))
                        }
                    }
                }
            },switched = {},clock = { now },launch = { it() }).use { reader ->
                repeat(12) { received.write(block,0,reader.read(block,0,block.size)) }
            }
            assertTrue(probes > 0)
            assertArrayEquals(content.copyOf(received.size()),received.toByteArray())
            assertEquals(if (fast) 1 else 0,track.stats()!!.switches)
            if (fast) assertEquals(RouteReason.SLOW,track.stats()!!.reason)
        }
    }

    @Test fun networkRefreshNeverDowngradesAndDecoderFailuresRemainSeparate() {
        val old = Stream("old",120,listOf(120,80),0,audio="a",codecId=7)
        val lower = old.copy(quality=80)
        val fresh = old.copy(url="new")
        assertNull(refreshedTrack(old,listOf(lower,old.copy(codecId=12),old.copy(audio=null))))
        assertEquals(fresh,refreshedTrack(old,listOf(lower,fresh)))
        assertTrue(isNetworkFailure(2002,null))
        assertTrue(isNetworkFailure(1003,null))
        assertFalse(isNetworkFailure(4001,null))
        assertFalse(isNetworkFailure(2000,IndexOutOfBoundsException()))
    }
}
