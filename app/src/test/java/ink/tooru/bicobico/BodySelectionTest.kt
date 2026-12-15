package ink.tooru.bicobico.content

import org.junit.Assert.assertEquals
import org.junit.Test

class BodySelectionTest {
    @Test fun dragInEitherDirectionCopiesOnlyTheSelectedLines() {
        val body = "前面第一行\n第二行后面"
        val units = BodySelection(body,emptyList())
        val forward = units.drag(units.unitAt(2),8)
        assertEquals("第一行\n第二行",body.substring(forward))
        assertEquals(forward,units.drag(units.unitAt(8),2))
        assertEquals("第",body.substring(units.drag(units.unitAt(2),2)))
    }

    @Test fun dragDoesNotSplitEmojiOrCombiningMarks() {
        val body = "开🙂e\u0301尾"
        val units = BodySelection(body,emptyList())
        assertEquals("🙂",body.substring(units.unitAt(2)))
        assertEquals("🙂e\u0301",body.substring(units.drag(units.unitAt(4),1)))
    }

    @Test fun inlineLinksAndEmotesAreCopiedOnceWithTheirOriginalText() {
        val body = "前[笑]看https://example.org后"
        val link = body.indexOf("https") until body.lastIndex
        val units = BodySelection(body,listOf(1..3,link))
        assertEquals("[笑]看https://example.org",body.substring(units.drag(units.unitAt(2),9)))
        assertEquals(link,units.unitAt(link.last))
    }

    @Test fun movingCaretCanCrossAndReturnWithoutDroppingTheFixedCaret() {
        val body = "第一行\n第二行"
        val units = BodySelection(body,emptyList())
        val initial = 1..3
        val crossed = units.resize(4,body.length,initial)
        assertEquals("第二行",body.substring(crossed))
        assertEquals(crossed,units.resize(4,4,crossed))
        assertEquals("第一行\n",body.substring(units.resize(4,0,crossed)))
    }

    @Test fun eitherHandleSnapsToWholeInlineAndCharacterBoundaries() {
        val body = "🙂[笑]e\u0301"
        val units = BodySelection(body,listOf(2..4))
        assertEquals("🙂",body.substring(units.resize(2,1,2..4)))
        assertEquals("[笑]",body.substring(units.resize(2,3,0..1)))
        assertEquals("[笑]",body.substring(units.resize(5,4,5..6)))
        assertEquals("e\u0301",body.substring(units.resize(5,6,2..4)))
    }
}
