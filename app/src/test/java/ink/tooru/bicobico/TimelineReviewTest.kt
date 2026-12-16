package ink.tooru.bicobico.content

import ink.tooru.bicobico.data.*
import ink.tooru.bicobico.player.*
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class TimelineReviewTest {
    private val intro = VideoMark(MarkSource.OFFICIAL,MarkKind.INTRO,0,50000)
    private val ad = VideoMark(MarkSource.COMMUNITY,MarkKind.SPONSOR,82500,82700)
    private val chapter = VideoMark(MarkSource.UP,MarkKind.CHAPTER,0,80000,"启航")
    private val options = TimelineOptions(community = SkipPolicy(enabled = true))

    @Test fun collapsedSpatialClipAndPointerAreaCoverOnlyTheBottomCapsule() {
        for (count in 0..3) {
            val height = timelineHeight(count,true)
            assertEquals(44,timelineHeight(count,false))
            for (density in 1..3) {
                val bottom = height*density
                val closed = hoverClipTop(bottom,44*density,false)
                assertEquals(44*density,bottom-closed)
                assertEquals(0,hoverClipTop(bottom,44*density,true))
                if (count == 3) {
                    for (distance in 50..140) assertTrue(bottom-distance*density < closed)
                }
            }
        }
        assertEquals(420L,COLLAPSE_DELAY)
    }

    @Test fun spatialConfirmationUsesPaintedRowsAndOnlyTheActionableAreas() {
        val tracks = VideoTimeline(listOf(intro,ad,chapter),options,100000).tracks
        val rows = tracks.map { it.targets(400f,100000) }
        assertEquals(ad,pinchTarget(rows,330f,23f))
        assertEquals(intro,pinchTarget(rows,200f,71f))
        assertNull(pinchTarget(rows,60f,71f)) // Colored interval body only inspects.
        assertEquals(chapter,pinchTarget(rows,1f,119f))
        assertEquals(chapter,pinchTarget(rows,319f,119f))
        assertNull(pinchTarget(rows,321f,119f))
        for (y in listOf(0f,45f,49f,94f,97f,144f,173f,188f,Float.NaN))
            assertNull(pinchTarget(rows,200f,y))
        assertNull(pinchTarget(rows,-1f,119f))
        assertNull(pinchTarget(emptyList(),0f,20f))
    }

    @Test fun packedShortTargetsKeepSeparatePinchAreasAndWholeTagsNeverJump() {
        val second = ad.copy(start = 82800,end = 82900)
        val full = ad.copy(kind = MarkKind.FULL,start = 0,end = 0)
        val row = MarkTrack(MarkSource.COMMUNITY,listOf(full,ad,second)).targets(260f,100000)
        row.forEach {
            assertEquals(if (it.mark == full) null else it.mark,pinchTarget(listOf(row),it.left+it.width/2,22f))
        }
    }

    @Test fun compactTracksLeaveSpaceForTheKnobAndEachOther() {
        val knobTop = 8f + 7f/2 + 12f/2
        assertTrue(miniTrackBottom(0) > knobTop)
        for (i in 1..2) {
            assertTrue(miniTrackBottom(i) > miniTrackBottom(i-1)+3)
            assertTrue(miniTrackInset(i) > miniTrackInset(i-1))
        }
        assertTrue(miniTrackBottom(2)+3 < CAPSULE_HEIGHT)
    }

    @Test fun descriptionsIdentifyBackupAndDifferentiatePoints() {
        val other = intro.copy(source = MarkSource.COMMUNITY)
        for (prefer in listOf(false,true)) {
            val t = VideoTimeline(listOf(intro,other),options.copy(preferCommunity = prefer),100000)
            for (mark in listOf(intro,other)) {
                val text = mark.description(t.dim(mark))
                assertTrue(text.startsWith(mark.source.label+" · 片头"))
                assertEquals(mark !in t.active,text.contains(" · 备用"))
                assertTrue(text.contains("跳至结束 00:50"))
            }
        }
        val point = chapter.copy(kind = MarkKind.POINT)
        assertNotEquals(chapter.chapterLabel,point.chapterLabel)
        assertTrue(point.description(false).contains("看点 · 启航"))
    }

    @Test fun missingNullAndBlankCidInheritGroupButDoNotOverrideExplicitMismatch() {
        val data = JSONArray("""[
            {"videoID":"BVmatch","cid":"9","segments":[
                {"cid":null,"actionType":"skip","category":"intro","segment":[0,1]},
                {"cid":"","actionType":"skip","category":"intro","segment":[1,2]},
                {"cid":"  ","actionType":"skip","category":"intro","segment":[2,3]},
                {"actionType":"skip","category":"intro","segment":[3,4]},
                {"cid":"10","actionType":"skip","category":"intro","segment":[4,5]}]},
            {"videoID":"BVmatch","segments":[{"cid":null,"actionType":"skip","category":"intro","segment":[5,6]}]},
            {"videoID":"BVother","cid":"9","segments":[{"actionType":"skip","category":"intro","segment":[6,7]}]}]""")
        assertEquals(listOf(0L,1000L,2000L,3000L),communityMarks(data,"BVmatch",9).map { it.start })
        assertEquals(listOf(4000L),communityMarks(data,"BVmatch",10).map { it.start })
        assertTrue(communityMarks(data,"BVmatch",11).isEmpty())
    }

    @Test fun preferenceIsShownOnlyForTwoEnabledCreditSources() {
        val disabled = options.copy(preferCommunity = true,categories = setOf(MarkKind.SPONSOR))
        assertFalse(disabled.showSourcePreference)
        for (kind in listOf(MarkKind.INTRO,MarkKind.OUTRO)) {
            val restored = disabled.copy(categories = disabled.categories + kind)
            assertTrue(restored.showSourcePreference)
            assertTrue(restored.preferCommunity)
            assertFalse(restored.copy(community = SkipPolicy()).showSourcePreference)
            assertFalse(restored.copy(official = SkipPolicy()).showSourcePreference)
        }
        assertTrue(options.showSourcePreference)
    }

    @Test fun displayRoundsToTenthsWithoutChangingTheUndoPosition() {
        for ((ms,expected) in listOf(18000L to "18",18437L to "18.4",18450L to "18.5",
            18999L to "19",100L to "0.1")) {
            val receipt = SkipReceipt(intro,intro.end-ms)
            assertEquals(expected,receipt.secondsLabel)
            assertEquals(ms,receipt.skippedMs)
            assertEquals(intro.end-ms,SkipControl().undo(receipt))
        }
    }
}
