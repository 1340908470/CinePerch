package ink.tooru.bicobico

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import ink.tooru.bicobico.content.canvasDown
import ink.tooru.bicobico.content.hoverOnly
import ink.tooru.bicobico.content.panoramaPointer
import ink.tooru.bicobico.content.isDoubleTap
import ink.tooru.bicobico.content.Replies
import ink.tooru.bicobico.content.VideoGesture
import ink.tooru.bicobico.content.VerticalGestures
import ink.tooru.bicobico.data.likeFields
import ink.tooru.bicobico.data.ServiceError
import ink.tooru.bicobico.content.CommentRating
import kotlinx.coroutines.runBlocking
import ink.tooru.bicobico.data.Comment
import ink.tooru.bicobico.data.commentPage
import ink.tooru.bicobico.player.InputPause
import ink.tooru.bicobico.player.SeekFeedback
import ink.tooru.bicobico.content.DanmakuStyle
import ink.tooru.bicobico.content.DanmakuColor
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InputInteractionTest {
    @Test fun panelHoverDoesNotHideEitherPressOfADoubleTap() {
        fun tap(at: Long, x: Float): PointerInputChange {
            val point = Offset(x,80f)
            val hover = PointerInputChange(PointerId(3),at,Offset.Zero,false,at-10,Offset.Zero,false,false)
            val down = PointerInputChange(PointerId(1),at,point,true,at-10,point,false,false)
            val start = requireNotNull(canvasDown(listOf(hover,down)))
            return PointerInputChange(start.id,at+70,point,false,at,start.position,true,false)
        }
        val first = tap(1000,120f)
        val second = tap(1230,126f)
        assertTrue(isDoubleTap(second.uptimeMillis-first.uptimeMillis,
            (second.position-first.position).getDistance(),10f))
    }

    @Test fun returningFromPanelAcceptsNewPressAlongsideHoverButNotAnotherDrag() {
        fun pointer(id: Long, pressed: Boolean, previous: Boolean) = PointerInputChange(
            PointerId(id), 100L, Offset.Zero, pressed, 90L, Offset.Zero, previous, false)
        val down = pointer(1,true,false)
        val hover = pointer(2,false,false)
        val release = pointer(2,false,true)
        val held = pointer(2,true,true)
        assertSame(down,canvasDown(listOf(hover,down)))
        assertSame(down,canvasDown(listOf(down,release)))
        assertNull(canvasDown(listOf(hover)))
        assertNull(canvasDown(listOf(held)))
        assertNull(canvasDown(listOf(held,down)))
        assertNull(canvasDown(listOf(down,pointer(2,true,false))))
        assertTrue(hoverOnly(listOf(hover)))
        assertFalse(hoverOnly(listOf(hover,release)))
        assertFalse(hoverOnly(listOf(hover,held)))
        down.consume() // The time link accepted this press before the canvas.
        assertNull(canvasDown(listOf(hover,down)))
    }

    @Test fun panoramaTracksThePinchingHandAcrossHoverPackets() {
        fun pointer(id: Long, pressed: Boolean, previous: Boolean) = PointerInputChange(
            PointerId(id),100L,Offset(200f,30f),pressed,90L,Offset(140f,30f),previous,false)
        val down = pointer(1,true,false)
        val hover = pointer(2,false,false)
        val move = pointer(1,true,true)
        val release = pointer(1,false,true)
        assertSame(down,panoramaPointer(listOf(hover,down),null))
        assertNull(panoramaPointer(listOf(hover),down.id))
        assertSame(move,panoramaPointer(listOf(pointer(2,true,false),move),down.id))
        assertSame(release,panoramaPointer(listOf(hover,release),down.id))
        assertNull(panoramaPointer(listOf(release),null))
    }

    @Test fun canvasPreviewTracksDragAndUndoUsesTheOriginalPosition() {
        val feedback = SeekFeedback()
        feedback.previewMs = 42000L
        assertEquals(42000L,feedback.displayedMs(11000L))
        feedback.previewMs = 0L
        assertEquals(0L,feedback.displayedMs(12000L))
        feedback.committed(10000L,0L)
        val change = requireNotNull(feedback.change)
        assertNull(feedback.undoTarget(change))
        feedback.previewMs = null
        assertEquals(500L,feedback.displayedMs(500L))
        assertEquals(10000L,feedback.undoTarget(change))
        feedback.committed(null,10000L)
        assertNull(feedback.change)
    }

    @Test fun staleUndoAndTimeoutCannotAffectANewerSeek() {
        val feedback = SeekFeedback()
        feedback.committed(0L,5000L)
        val first = requireNotNull(feedback.change)
        feedback.committed(0L,5000L)
        feedback.dismiss(first)
        assertNull(feedback.undoTarget(first))
        val latest = requireNotNull(feedback.change)
        assertEquals(0L,feedback.undoTarget(latest))
        feedback.dismiss(latest)
        assertNull(feedback.undoTarget(latest))
        feedback.committed(5000L,5000L)
        assertNull(feedback.change)
    }

    @Test fun danmakuStyleUsesStableColorNamesAndHalfDpOutlines() {
        val defaults = DanmakuStyle()
        assertEquals(DanmakuColor.WHITE,defaults.fill)
        assertEquals(DanmakuColor.PINK,defaults.outline)
        assertEquals(.5f,defaults.strokeDp,0f)
        for (color in DanmakuColor.entries) {
            assertEquals(color,DanmakuColor.restore(color.name,defaults.fill))
        }
        assertEquals(defaults.fill,DanmakuColor.restore("unknown",defaults.fill))
        assertEquals(defaults.outline,DanmakuColor.restore(null,defaults.outline))
        assertEquals(0f,defaults.copy(strokeHalfDp = 0).strokeDp,0f)
        assertEquals(1.5f,defaults.copy(strokeHalfDp = 3).strokeDp,0f)
        assertEquals(4f,defaults.copy(strokeHalfDp = DanmakuStyle.strokeRange.last).strokeDp,0f)
    }

    @Test fun quickMixedSeeksReturnToTheFirstPositionAndRenewTheDeadline() {
        var now = 0L
        val feedback = SeekFeedback { now }
        feedback.committed(90_000,10_000)
        val first = requireNotNull(feedback.change)
        now = 1999
        feedback.committed(10_000,40_000,gestureMs = 1000)
        now += 999
        feedback.committed(40_000,75_000)
        val last = requireNotNull(feedback.change)
        assertEquals(75_000L,last.destination)
        feedback.dismiss(first)
        assertEquals(10_000L,feedback.remainingMs(last))
        now += 9999
        assertEquals(90_000L,feedback.undoTarget(last))
        now++
        assertNull(feedback.undoTarget(last))
    }

    @Test fun fullSecondGapAndLongDragsBreakTheChainInBothDirections() {
        var now = 0L
        val feedback = SeekFeedback { now }
        feedback.committed(5000,10000)
        now = 1000
        feedback.committed(10000,20000)
        assertEquals(10000L,feedback.change?.origin)
        now += 1002
        feedback.committed(20000,5000,gestureMs = 1001)
        assertEquals(20000L,feedback.change?.origin)
        now += 1
        feedback.committed(5000,9000)
        assertEquals(5000L,feedback.change?.origin)
        now += 1
        feedback.committed(9000,5000)
        assertNull(feedback.change)
    }

    @Test fun pinchDriftBeforeHoldDoesNotStartADrag() {
        for ((x,y) in listOf(8f to 8f, -11f to 0f, 0f to 11f)) {
            val drift = VideoGesture.PENDING.move(x,y,10f)
            assertEquals(VideoGesture.ACCELERATE,drift.move(0f,0f,10f).hold())
        }
    }

    @Test fun accelerationCannotTurnIntoADragBeforeFingerUp() {
        val held = VideoGesture.PENDING.hold()
        assertEquals(VideoGesture.ACCELERATE,held)
        assertEquals(held,held.move(900f,0f,10f))
        assertEquals(held,held.move(-900f,1000f,10f))
        val next = VideoGesture.PENDING.move(15f,2f,10f)
        assertEquals(VideoGesture.SEEK,next)
        assertEquals(next,next.hold())
        assertEquals(VideoGesture.LEVEL,VideoGesture.PENDING.move(2f,15f,10f,allowLevel = true).hold())
        assertEquals(VideoGesture.PENDING,VideoGesture.PENDING.move(5f,5f,10f))
    }

    @Test fun dragAndScrollRespectEachSideIndependently() {
        for (brightness in listOf(false,true)) for (volume in listOf(false,true)) {
            val gestures = VerticalGestures(brightness,volume)
            assertEquals(brightness || volume,gestures.enabled)
            for (left in listOf(false,true)) {
                val expected = if (left) brightness else volume
                val allow = gestures.allows(left)
                for (dy in listOf(-38f,38f)) {
                    assertEquals(if (expected) VideoGesture.LEVEL else VideoGesture.IGNORED,
                        VideoGesture.PENDING.move(3f,dy,10f,allow))
                    assertEquals(expected,gestures.allowsScroll(left,0f,dy))
                    assertFalse(gestures.allowsScroll(left,40f,dy))
                }
                assertFalse(gestures.allowsScroll(left,0f,0f))
                assertEquals(VideoGesture.SEEK,VideoGesture.PENDING.move(30f,2f,10f,allow))
                assertEquals(VideoGesture.ACCELERATE,VideoGesture.PENDING.move(2f,3f,10f,allow).hold())
            }
        }
    }

    @Test fun disabledSwipeCannotBecomeATapHoldOrSeekAfterCrossingTheMiddle() {
        val disabled = VideoGesture.PENDING.move(2f,55f,10f,allowLevel = false)
        assertEquals(VideoGesture.IGNORED,disabled)
        assertEquals(disabled,disabled.hold())
        assertEquals(disabled,disabled.move(150f,60f,10f,allowLevel = true))
        assertEquals(disabled,disabled.move(0f,0f,10f,allowLevel = false))
    }

    @Test fun resumesOnlyWhenInputActuallyInterruptedPlayback() {
        val hold = InputPause()
        val comment = Any()
        assertFalse(hold.acquire(comment,false))
        assertFalse(hold.release(comment))
        assertTrue(hold.acquire(comment,true))
        assertFalse(hold.acquire(comment,false))
        assertTrue(hold.release(comment))
        assertFalse(hold.release(comment))
    }

    @Test fun staleBlurCannotResumeAfterTransferOrManualPause() {
        val hold = InputPause()
        val comment = Any()
        val danmaku = Any()
        hold.acquire(comment,true)
        assertFalse(hold.acquire(danmaku,false))
        assertFalse(hold.release(comment))
        assertTrue(hold.active)
        assertTrue(hold.release(danmaku))
        hold.acquire(comment,true)
        hold.cancel()
        assertFalse(hold.release(comment))
    }

    @Test fun blankDraftDropsQuoteAndNonblankDraftRetainsTarget() {
        val state = Replies()
        val reply = Comment("作者","原评论",id = 17)
        for (blank in listOf("","  ","　\n")) {
            state.target = reply
            state.draft = blank
            state.finishEditing()
            assertNull(state.target)
        }
        state.target = reply
        state.draft = " 一条回复 "
        state.finishEditing()
        assertSame(reply,state.target)
        assertEquals(" 一条回复 ",state.draft)
    }

    @Test fun nestedPreviewLinksSenderAndQuotedNamesAlongsideEmotes() {
        val data = JSONObject("""{"replies":[{"member":{"mid":"61","uname":"甲"},"content":{"message":"主楼"},
          "replies":[{"mid":0,"member":{"mid":"62","uname":"乙"},
          "content":{"message":"回复 @甲 : @丙 @丁 [笑]","members":[{"mid":"63","uname":"丙"}],
          "at_name_to_mid":{"丁":64},"emote":{"[笑]":{"url":"//i.example.org/smile"}}}}]}]}""")
        val preview = commentPage(data,1).items.single().preview.single()
        assertEquals(62L,preview.mid)
        assertEquals(mapOf("@甲" to 61L,"@丙" to 63L,"@丁" to 64L),preview.mentions)
        assertEquals("https://i.example.org/smile",preview.emotes["[笑]"])
    }

    @Test fun replyActionUsesContentTypeAndLoggedInState() {
        val root = commentPage(JSONObject("""{"replies":[{"rpid":71,"like":11,"action":1,
            "content":{"message":"主楼"},"replies":[{"rpid":72,"action":2,"content":{"message":"子楼"}}]}]}"""),1)
            .items.single()
        assertTrue(root.liked)
        assertFalse(root.preview.single().liked)
        assertEquals(mapOf("oid" to "17","rpid" to "72","type" to "11","action" to "1"),
            likeFields(17,11,72,true))
        assertEquals("0",likeFields(17,1,71,false)["action"])
    }

    @Test fun likesShareStateIgnoreDuplicateTapsAndKeepCountOnFailure() = runBlocking {
        val parent = Comment("甲","内容",id = 71,likes = 8)
        val list = Replies()
        val thread = list.repliesFor(parent)
        thread.likes.toggle(parent) { like ->
            assertTrue(like)
            assertTrue(list.likes.busy(71))
            list.likes.toggle(parent) { fail("duplicate request") }
        }
        assertEquals(CommentRating(true,9),list.likes.rating(parent))
        list.likes.toggle(parent) { throw ServiceError("请求失败") }
        assertFalse(thread.likes.busy(71))
        assertEquals("请求失败",thread.likes.error)
        assertEquals(CommentRating(true,9),thread.likes.rating(parent))
        list.likes.toggle(parent) { assertFalse(it) }
        assertEquals(CommentRating(false,8),thread.likes.rating(parent))
        assertNull(thread.likes.error)
        assertEquals(CommentRating(false,0),CommentRating(true,0).toggled())
    }
}
