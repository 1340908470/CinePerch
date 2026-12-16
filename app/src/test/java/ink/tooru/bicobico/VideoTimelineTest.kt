package ink.tooru.bicobico.data

import ink.tooru.bicobico.player.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VideoTimelineTest {
    private val op = VideoMark(MarkSource.OFFICIAL,MarkKind.INTRO,151000,241000)
    private val ed = VideoMark(MarkSource.OFFICIAL,MarkKind.OUTRO,1315000,1405000)
    private val otherOp = op.copy(source = MarkSource.COMMUNITY,start = 149000,end = 239000)
    private val otherEd = ed.copy(source = MarkSource.COMMUNITY,start = 1313000,end = 1402000)
    private val ad = VideoMark(MarkSource.COMMUNITY,MarkKind.SPONSOR,540000,570000)
    private val chapter = VideoMark(MarkSource.UP,MarkKind.CHAPTER,0,151000,"启航")
    private val enabled = TimelineOptions(community = SkipPolicy(enabled = true,mode = SkipMode.AUTO))
    private val all = listOf(chapter,op,ed,otherOp,otherEd,ad)
    private fun timeline(options: TimelineOptions = enabled, data: List<VideoMark> = all) =
        VideoTimeline(data,options,1421000)

    @Test fun officialSeasonAndStreamUseSecondsAndPreserveCreditsScene() {
        val episode = JSONObject("""{"id":232466,"skip":{"op":{"start":151,"end":241},"ed":{"start":1315,"end":1405}}}""")
        assertEquals(listOf(op,ed),seasonMarks(episode))
        val info = JSONObject("""{"clip_info_list":[{"clipType":"CLIP_TYPE_OP","start":151,"end":241},
            {"clipType":"CLIP_TYPE_ED","start":1315,"end":1405},{"clipType":"UNKNOWN","start":1,"end":2}]}""")
        assertEquals(listOf(op,ed),streamMarks(info))
        val target = SkipControl().due(timeline(),1315000,true)!!
        assertEquals(16000L,1421000-target.end)
    }

    @Test fun zeroStartCanSkipButInvalidIntervalsCannot() {
        val raw = seasonMarks(JSONObject("""{"skip":{"op":[0,90],"ed":[0,0]}}"""))
        val player = SkipControl()
        assertEquals(90000L,player.due(timeline(data = raw),0,true)?.end)
        assertNull(player.due(timeline(data = raw),0,false))
        assertTrue(seasonMarks(JSONObject("""{"skip":{"op":{"start":5,"end":3},"ed":[-2,12]}}""")).isEmpty())
    }

    @Test fun privacyPrefixHasNoVideoIdentityOrCredentials() {
        val request = CommunityLookup.request("BV1xx411c7mD")
        assertEquals("GET",request.method)
        assertEquals("bsb.prts.cc",request.url.host)
        assertEquals("/api/skipSegments/4df8",request.url.encodedPath)
        assertFalse(request.url.toString().contains("BV1xx411c7mD"))
        assertEquals(setOf("categories","actionTypes"),request.url.queryParameterNames)
        assertEquals(0,request.headers.size)
        assertFalse(TimelineOptions().community.enabled)
    }

    @Test fun hashCollisionsAndDifferentPartsNeverLeakIntoCurrentCid() {
        val groups = JSONArray("""[
            {"videoID":"BVother","segments":[{"cid":9,"actionType":"skip","category":"sponsor","segment":[1,2]}]},
            {"videoID":"BVtest","segments":[
              {"cid":"9","actionType":"skip","category":"sponsor","segment":[540,570]},
              {"cid":4,"actionType":"skip","category":"intro","segment":[1,2]},
              {"actionType":"skip","category":"outro","segment":[4,5]},
              {"cid":9,"actionType":"skip","category":"unknown","segment":[2,3]},
              {"cid":9,"actionType":"skip","category":"interaction","segment":[45.25,45.35]},
              {"cid":9,"actionType":"poi","category":"poi_highlight","segment":[75,75]},
              {"cid":9,"actionType":"full","category":"sponsor","segment":[0,1421]}]}]""")
        val raw = communityMarks(groups,"BVtest",9)
        assertEquals(4,raw.size)
        assertEquals(listOf(45250L,540000L),timeline(data = raw).active.map { it.start })
        assertEquals(listOf(MarkKind.FULL,MarkKind.HIGHLIGHT),raw.filterNot { it.skippable }.map { it.kind })
        assertNull(SkipControl().due(timeline(data = raw),75000,true))
        assertTrue(communityMarks(groups,"BVtest",55).isEmpty())
    }

    @Test fun chaptersFollowPreviewAtBoundariesAndCarryTitle() {
        val data = JSONObject("""{"view_points":[{"type":2,"from":151,"to":241,"content":"看点标题"},
            {"from":0,"content":"启航"},{"from":-1,"to":0},{"content":"缺时间"}]}""")
        val chapters = parseChapters(data)
        assertEquals(chapter,chapters.chapterAt(150999))
        assertEquals("看点标题",chapters.chapterAt(151000)?.title)
        assertNull(chapters.chapterAt(241000))
        assertTrue(parseChapters(JSONObject()).isEmpty())
    }

    @Test fun chooseEachEndIndependentlyEvenWhenPreferredSourceIsIncomplete() {
        for (prefer in listOf(true,false)) {
            val options = enabled.copy(preferCommunity = prefer)
            val t = timeline(options)
            assertEquals(listOf(if (prefer) otherOp else op,ad,if (prefer) otherEd else ed),t.active)
            assertEquals(prefer,t.dim(op))
            assertEquals(!prefer,t.dim(otherOp))
            assertEquals(listOf(otherOp,ed),timeline(options,listOf(otherOp,ed)).active)
            assertEquals(listOf(op,otherEd),timeline(options,listOf(op,otherEd)).active)
        }
    }

    @Test fun lateCommunityLookupDefersOnlyConflictingDecisions() {
        val preferred = enabled.copy(preferCommunity = true)
        assertTrue(VideoTimeline(listOf(op),preferred,1421000,true).active.isEmpty())
        assertEquals(listOf(op),timeline(preferred,listOf(op)).active)
        assertEquals(listOf(op),VideoTimeline(listOf(op),enabled,1421000,true).active)
    }

    @Test fun oneCancellationOrSkipCoversBothSourcesButNotOtherAds() {
        val control = SkipControl()
        val prefer = timeline(enabled.copy(preferCommunity = true))
        control.cancel(op)
        assertNull(control.prompt(prefer,149000))
        assertNull(control.due(timeline(),151000,true))
        control.skip(ad,544000)
        val later = ad.copy(start = 575000,end = 585000)
        assertEquals(later,control.due(timeline(data = listOf(ad,later)),575000,true))
        val one = SkipControl()
        one.skip(otherOp,149000)
        assertNull(one.due(timeline(),239000,true))
        assertEquals(op,SkipControl().due(timeline(),151000,true))
    }

    @Test fun officialNoActionKeepsBothLabelsAndManualJumpsWithoutPromptsOrSkips() {
        val options = TimelineOptions(official = SkipPolicy(enabled = true,mode = SkipMode.NONE))
        val t = timeline(options)
        val control = SkipControl()
        assertEquals(listOf(chapter,op,ed),t.labelMarks)
        assertTrue(t.active.isEmpty())
        for (mark in listOf(op,ed)) {
            for (ms in listOf(mark.start - 5000,mark.start,mark.end - 1)) {
                assertNull(control.prompt(t,ms))
                assertNull(control.due(t,ms,true))
            }
            assertEquals(mark,control.skip(mark,mark.start)?.mark)
        }
    }

    @Test fun officialNoActionLeavesCommunityInControlWithoutChangingSavedPriority() {
        val options = enabled.copy(official = enabled.official.copy(mode = SkipMode.NONE))
        assertFalse(options.showSourcePreference)
        val t = timeline(options)
        assertEquals(listOf(otherOp,ad,otherEd),t.active)
        assertFalse(t.dim(otherOp))
        assertEquals(otherOp,SkipControl().due(t,op.start,true))
        assertEquals(listOf(otherOp),timeline(options,listOf(op,otherOp,ed)).active)
        val restored = timeline(options.copy(official = enabled.official))
        assertEquals(listOf(op,ad,ed),restored.active)
    }

    @Test fun defaultCommunityModeKeepsLabelsAndManualActionsButNeverPromptsOrSkips() {
        val options = TimelineOptions(community = SkipPolicy(enabled = true),preferCommunity = true)
        val t = timeline(options,listOf(ad,otherOp))
        val control = SkipControl()
        assertTrue(t.showTopBar)
        assertEquals(listOf(otherOp,ad),t.labelMarks)
        assertTrue(t.active.isEmpty())
        for (ms in listOf(144000L,149000L,535000L,540000L,552000L,569999L)) {
            assertNull(control.prompt(t,ms))
            assertNull(control.due(t,ms,true))
        }
        assertEquals(18000L,control.skip(ad,552000L)?.skippedMs)
    }

    @Test fun inactiveCommunityPolicyNeverBlocksOfficialCreditsOrForgetsPriority() {
        val options = enabled.copy(community = enabled.community.copy(mode = SkipMode.NONE),preferCommunity = true)
        assertFalse(options.showSourcePreference)
        val t = VideoTimeline(all,options,1421000,waitingForCommunity = true)
        assertEquals(listOf(op,ed),t.active)
        assertFalse(t.dim(op))
        assertEquals(op,SkipControl().prompt(t,146000)?.mark)
        assertEquals(ed,SkipControl().due(t,1315000,true))
        val restored = timeline(options.copy(community = enabled.community))
        assertEquals(listOf(otherOp,ad,otherEd),restored.active)
    }

    @Test fun remindersWaitForClickAfterZeroEvenWhilePlaying() {
        val t = timeline(enabled.copy(community = SkipPolicy(true,SkipMode.REMIND,true,5)))
        val c = SkipControl()
        assertNull(c.prompt(t,534999))
        assertEquals(5L,c.prompt(t,535000)?.seconds)
        assertEquals(1L,c.prompt(t,539999)?.seconds)
        for (ms in listOf(540000L,542000L,569999L)) {
            assertNull(c.due(t,ms,true))
            assertEquals(0L,c.prompt(t,ms)?.seconds)
        }
        assertNull(c.prompt(t,570000))
        assertEquals(op,c.due(t,151000,true))
    }

    @Test fun earlyOffChangesOnlyPreviewsAndPauseNeverExecutes() {
        val c = SkipControl()
        for (mode in listOf(SkipMode.REMIND,SkipMode.AUTO)) {
            val t = timeline(enabled.copy(community = SkipPolicy(true,mode,false)))
            assertNull(c.prompt(t,539999))
            assertEquals(ad,c.prompt(t,540000)?.mark)
            assertNull(c.due(t,540000,false))
            assertEquals(if (mode == SkipMode.AUTO) ad else null,c.due(t,540000,true))
        }
    }

    @Test fun undoAndDraggingBackProtectReplayAndMeasureOnlyRemainder() {
        val c = SkipControl()
        val last = c.skip(ad,552000)!!
        assertEquals(18000L,last.skippedMs)
        assertEquals(552000L,c.undo(last))
        assertNull(c.due(timeline(),553000,true))
        c.userSeek(timeline(),622000)
        c.userSeek(timeline(),540000)
        assertNull(c.due(timeline(),540000,true))
        assertNull(c.skip(ad,570000))
        assertEquals(ed,c.due(timeline(),1315000,true))
    }

    @Test fun chapterTabRequiresVisibleCreatorChaptersOrPoints() {
        assertFalse(timeline(data = emptyList()).showChapterTab)
        assertFalse(timeline(data = listOf(op,ed,ad)).showChapterTab)
        assertFalse(timeline(enabled.copy(chapters = false)).showChapterTab)
        assertFalse(timeline(data = listOf(chapter.copy(start = 1421000,end = 1500000))).showChapterTab)
        assertTrue(timeline(enabled.copy(top = TopBarMode.OFF),listOf(chapter)).showChapterTab)
        assertTrue(timeline(data = listOf(chapter.copy(kind = MarkKind.POINT))).showChapterTab)
    }

    @Test fun autoBarRequiresAtLeastOneEnabledTimestampedLabel() {
        assertFalse(timeline(data = emptyList()).showTopBar)
        assertFalse(timeline(data = listOf(ad.copy(kind = MarkKind.FULL,start = 0,end = 0))).showTopBar)
        assertFalse(timeline(TimelineOptions(chapters = false),listOf(chapter,ad)).showTopBar)
        assertFalse(timeline(enabled.copy(categories = emptySet()),listOf(ad)).showTopBar)
        for (mark in listOf(chapter,op,ed,ad,ad.copy(kind = MarkKind.HIGHLIGHT,end = ad.start))) {
            assertTrue(timeline(data = listOf(mark)).showTopBar)
        }
        assertTrue(timeline(enabled.copy(top = TopBarMode.ALWAYS),emptyList()).showTopBar)
        assertFalse(timeline(enabled.copy(top = TopBarMode.OFF)).showTopBar)
    }

    @Test fun displayModesAndFeatureFlagsDoNotShareState() {
        assertEquals(listOf(true,true,false),TopBarMode.entries.map { it.visible(true) })
        assertEquals(listOf(true,false,false),TopBarMode.entries.map { it.visible(false) })
        val off = timeline(enabled.copy(top = TopBarMode.OFF))
        assertEquals(listOf(chapter),off.chapters)
        assertEquals(listOf(op,ad,ed),off.active)
        assertEquals(3,off.tracks.size)
        val noOfficial = timeline(enabled.copy(official = SkipPolicy(),chapters = false))
        assertEquals(listOf(MarkSource.COMMUNITY),noOfficial.tracks.map { it.source })
        assertEquals(listOf(otherOp,ad,otherEd),noOfficial.active)
        assertEquals(listOf(op,ed),timeline(TimelineOptions()).active)
        assertTrue(timeline(data = emptyList()).tracks.isEmpty())
        assertEquals(listOf(op,ad,otherEd),timeline(enabled.copy(preferCommunity = true,
            categories = enabled.categories - MarkKind.INTRO)).active)
    }

    @Test fun shortAdjacentTargetsAtEitherEdgeStayReachable() {
        val raw = listOf(100L,110L,999990L,1000000L).map { ad.copy(start = it-10,end = it) }
        val x = targetStarts(raw,300f,1000000,44f)
        assertEquals(0f,x.first(),.01f)
        assertEquals(256f,x.last(),.01f)
        assertTrue(x.zipWithNext().all { (a,b) -> b-a >= 44f })
    }
}
