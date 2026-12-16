package ink.tooru.bicobico.data

import ink.tooru.bicobico.content.thumbnailUrl
import org.junit.Assert.*
import org.junit.Test

class ListPerformanceTest {
    @Test fun appendChecksOnlyIncomingKeysAndKeepsTheFirstCopy() {
        var reads = 0
        val index = PageIndex<Int,Int> { reads++; it }
        val old = (1..1000).toList()
        val first = index.append(old,listOf(1000,1001,1001))
        assertEquals((1..1001).toList(),first)
        reads = 0
        val second = index.append(first,listOf(1,1002,1003))
        assertEquals(3,reads)
        assertEquals((1..1003).toList(),second)
        assertSame(second,index.append(second,listOf(1,2)))
    }

    @Test fun refreshRemovalAndAnonymousRowsDoNotLeaveStaleKeys() {
        val index = PageIndex<Int,Int> { it.takeIf { id -> id > 0 } }
        val first = index.append(emptyList(),listOf(1,2,3))
        assertEquals(listOf(1,3,2),index.append(first - 2,listOf(2,3)))
        assertEquals(listOf(2,1,0,0),index.append(listOf(2),listOf(1,2,0,0)))
    }

    @Test fun thumbnailsOnlyTransformPlainStaticCdnImages() {
        val url = "https://i0.hdslb.com/bfs/archive/test.jpg"
        assertEquals("$url@640w.webp",thumbnailUrl(url,640))
        for (original in listOf("$url?token=test","$url@320w.webp","$url#fragment",
            url.replace("jpg","gif"),url.replace("hdslb.com","hdslb.com.invalid"),"")) {
            assertEquals(original,thumbnailUrl(original,640))
        }
    }

    @Test fun compactCountsAndLongDurationsKeepTheirDisplayFormat() {
        assertEquals("9999",countLabel(9999))
        assertEquals("1.0万",countLabel(10499))
        assertEquals("1.1万",countLabel(10500))
        assertEquals("1.0亿",countLabel(100000000))
        assertEquals("1.1亿",countLabel(105000000))
        assertEquals("123:05:09",timeLabel(123*3600L + 309))
    }
}
