package ink.tooru.bicobico.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlaybackQualityTest {
    private fun formats(vararg tracks: Pair<Int,Int>): JSONObject {
        val videos = tracks.joinToString(",") { (q,c) ->
            """{"id":$q,"codecid":$c,"baseUrl":"https://cdn/$q/$c"}"""
        }
        return JSONObject("""{"support_formats":[{"quality":120,"need_vip":1},{"quality":80,"need_login":true}],
            "dash":{"video":[$videos],"audio":[{"baseUrl":"https://cdn/audio"}]}}""")
    }

    private fun account(status: Int) = profile(JSONObject("""{"mid":1,"isLogin":true,"vipStatus":$status}"""))

    @Test fun membershipOnlyRestrictsMissingTracks() {
        val data = formats(64 to 7)
        assertEquals(QualityReason.LOGIN,data.restriction(120,null))
        assertEquals(QualityReason.VIP,data.restriction(120,account(0)))
        assertEquals(80,data.missingQuality(120,account(0)))
        assertEquals(120,data.missingQuality(120,account(1)))
        val unknown = profile(JSONObject("""{"mid":1,"isLogin":true}"""))
        assertNull(unknown.vipActive)
        assertNull(data.restriction(120,unknown))
        assertNull(formats(120 to 12,80 to 7).missingQuality(120,account(0)))
    }

    @Test fun supplementedTracksStayWithinRequestedQualityAndTryAllCodecsFirst() {
        val first = formats(127 to 13,120 to 13,116 to 7,112 to 7,80 to 7,64 to 7)
        val extra = formats(120 to 12,120 to 13,64 to 7)
        val choices = dashChoices(first,120,extra)
        assertEquals(listOf(120,120,116,112,80,64),choices.map { it.quality })
        assertEquals(listOf(12,13),choices.take(2).map { it.codecId })
        assertTrue(choices.all { 127 in it.options })
        assertEquals(120,dashChoices(first,120).first().quality)
    }

    @Test fun invalidOrRestrictedSupplementPreservesOriginal() {
        val first = formats(80 to 7)
        for (flag in listOf("is_preview","is_drm")) {
            assertEquals(80,dashChoices(first,120,formats(120 to 12).put(flag,true)).single().quality)
        }
        assertEquals(80,dashChoices(first,120,null).single().quality)
        assertEquals(120,dashChoices(first,120,formats(120 to 12)).first().quality)
    }

    @Test fun unsupportedFormatsAreFilteredWithoutChangingFutureSelections() {
        val data = formats(127 to 13,126 to 12,125 to 12,120 to 12,80 to 7)
        assertEquals(listOf(120,80),dashChoices(data,127) { it.optInt("codecid") != 13 }.map { it.quality })
        assertEquals(127,dashChoices(data,127).first().quality)
        assertEquals(125,dashChoices(data,125).first().quality)
        assertTrue(dashChoices(data,127) { false }.isEmpty())
    }

    @Test fun supplementFollowsTheSameOrderAsPlayback() {
        val data = formats(127 to 13,80 to 7)
        data.getJSONArray("support_formats").put(JSONObject().put("quality",125))
        assertEquals(120,data.missingQuality(127,account(1)))
        assertEquals(125,data.missingQuality(125,account(1)))
    }

    @Test fun onlyLowerPlaybackQualityShowsNotice() {
        assertNull(downgradeNotice(127,127))
        assertNull(downgradeNotice(120,120))
        assertNull(downgradeNotice(0,80))
        assertNull(downgradeNotice(80,120))
        assertNull(downgradeNotice(120,0))
        assertEquals("画质已回退至 4K",downgradeNotice(127,120))
    }

    @Test fun errorsDistinguishConnectionDecoderAndTimeout() {
        assertEquals(QualityReason.PARSE,playbackFailure(2000,java.io.IOException(IndexOutOfBoundsException())))
        assertEquals(QualityReason.PARSE,playbackFailure(3001))
        assertEquals(QualityReason.NETWORK,playbackFailure(2004))
        assertEquals(QualityReason.DECODE,playbackFailure(4003))
        assertEquals(QualityReason.TIMEOUT,playbackFailure(1003))
        assertEquals(QualityReason.PLAYER,playbackFailure(0))
    }
}
