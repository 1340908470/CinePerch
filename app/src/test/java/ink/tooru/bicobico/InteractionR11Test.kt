package ink.tooru.bicobico.data

import ink.tooru.bicobico.player.DepthStabilizer
import java.nio.ByteBuffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class InteractionR11Test {
    private val first = """{"rpid":11,"content":{"message":"置顶正文"},"action":1}"""
    private val photo = """{"rpid":12,"content":{"message":"","pictures":[
        {"img_src":"//i.example/a","img_width":240,"img_height":120},
        {"img_src":"http://i.example/b"},{"img_src":"file:///private"}]}}"""

    @Test fun pinnedCommentPrecedesOrdinaryRowsWithoutChangingPaging() {
        val data = JSONObject("""{"page":{"count":4,"size":2},"top_replies":[$first],"upper":{"top":$first},
            "replies":[$photo,$first]}""")
        val result = commentPage(data,1)
        assertEquals(listOf(11L,12L),result.items.map { it.id })
        assertTrue(result.items.first().pinned && result.items.first().liked)
        assertTrue(result.more)
        assertEquals(4,result.total)
        assertFalse(commentPage(data,2).more)
        assertTrue(commentPage(data,2).items.none { it.pinned })
        assertTrue(commentPage(data,1,thread = true).items.none { it.pinned })
    }

    @Test fun preservesImageOnlyRepliesAndTheirAspectRatios() {
        val row = commentPage(JSONObject("""{"replies":[{"rpid":1,"content":{"message":"主楼"},"replies":[$photo]}]}"""),1)
            .items.single().preview.single()
        assertEquals("",row.message)
        assertEquals(listOf(Picture("https://i.example/a",2f),Picture("https://i.example/b",1f)),row.pictures)
        assertEquals(2,commentPage(JSONObject("""{"top":{"upper":$photo}}"""),1).items.single().pictures.size)
    }

    @Test fun handlesInlinePinAndAnEmptyOrdinaryList() {
        val pin = JSONObject(first).put("reply_control",JSONObject().put("is_up_top",true))
        assertTrue(commentPage(JSONObject("""{"replies":[$photo,$pin]}"""),1).items.first().pinned)
        val only = commentPage(JSONObject("""{"upper":{"top":$first},"replies":null}"""),1)
        assertTrue(only.items.single().pinned)
        assertFalse(only.more)
    }

    @Test fun interactionStateAndExplicitWriteArguments() {
        assertEquals(VideoRelation(true,1,false),videoRelation(JSONObject("""{"like":true,"coin":1,"favorite":0}""")))
        assertTrue(runCatching { videoRelation(JSONObject()) }.isFailure)
        assertEquals("1",videoLikeFields(91,true)["like"])
        assertEquals("2",videoLikeFields(91,false)["like"])
        assertEquals("2",coinFields(91,2,2)["multiply"])
        assertEquals("0",coinFields(91,1,1)["select_like"])
        assertTrue(runCatching { coinFields(91,2,1) }.isFailure)
        assertTrue(runCatching { coinFields(91,1,0) }.isFailure)
        assertEquals(1,videoInfo(JSONObject("""{"copyright":2}""")).coinLimit)
    }

    @Test fun onlyChangedFavoritesAreSubmitted() {
        val folders = videoFolders(JSONObject("""{"list":[{"id":1,"title":"a","fav_state":1},{"id":2,"title":"b","fav_state":0}]}"""))
        assertEquals(listOf(true,false),folders.map { it.chosen })
        val diff = folderFields(91,setOf(1,3),setOf(2,3,4))
        assertEquals("1",diff["del_media_ids"])
        assertEquals("2,4",diff["add_media_ids"])
        assertTrue(runCatching { folderFields(91,setOf(1),setOf(1)) }.isFailure)
    }

    @Test fun stationaryBackgroundResistsOffsetAndScalePulses() {
        val side = 64
        val stable = DepthStabilizer(side)
        val map = ByteBuffer.allocate(side*side)
        val anchor = FloatArray(side*side) { .17f + .65f*(it%side)/side }
        val luma = ByteArray(anchor.size) { (it%side+50).toByte() }
        stable.update(anchor,luma,1,map)
        val original = map.array().clone()
        repeat(20) { j ->
            val raw = FloatArray(anchor.size) { if (j%2 == 0) .12f+anchor[it]*.8f else anchor[it]*1.13f-.06f }
            stable.update(raw,luma,1,map)
            assertArrayEquals(original,map.array())
        }
    }

    @Test fun steepEdgesDoNotStretchOrCollapseThePicture() {
        val side = ink.tooru.bicobico.player.SIDE
        val map = ByteBuffer.allocate(side*side)
        val split = FloatArray(side*side) { if (it%side < side/2) .1f else .9f }
        DepthStabilizer(side).update(split,ByteArray(split.size),0,map)
        fun z(x: Int) = (map[x].toInt() and 255)/255f
        assertEquals(.1f,z(0),.003f)
        assertEquals(.9f,z(side-1),.003f)
        for (x in 1 until side) {
            assertTrue(abs(z(x)-z(x-1)) <= .028f)
            assertEquals(1f,z(x)+z(side-1-x),.005f)
        }
    }

    @Test fun realMotionAndSeekingStillChangeDepth() {
        val side = 64
        val stable = DepthStabilizer(side)
        val map = ByteBuffer.allocate(side*side)
        val scene = FloatArray(side*side) { .15f+.7f*(it%side)/side }
        val luma = ByteArray(scene.size)
        stable.update(scene,luma,1,map)
        val original = map.array().clone()
        for (i in 0..511) { luma[i] = 90; scene[i] = .93f }
        stable.update(scene,luma,1,map)
        assertTrue((map[0].toInt() and 255) > (original[0].toInt() and 255))
        assertEquals(original[3000],map[3000])
        stable.update(scene,luma,2,map)
        assertTrue(abs((map[0].toInt() and 255)-.93f*255)<1f)
    }
}
