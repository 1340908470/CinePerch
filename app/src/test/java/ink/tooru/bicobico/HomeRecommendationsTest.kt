package ink.tooru.bicobico

import ink.tooru.bicobico.content.homeTabs
import ink.tooru.bicobico.data.*
import org.junit.Assert.*
import org.junit.Test

class HomeRecommendationsTest {
    @Test fun popularSitsNextToHomeAndAllChannelsFitWithSearch() {
        assertEquals(listOf("推荐","热门","直播","番剧","影视","动态"),homeTabs.map { it.label })
        assertEquals(Channel.entries.toSet() - Channel.MINE,homeTabs.toSet())
        assertTrue(homeTabs.size + 1 <= 7)
    }

    private fun card(i: Int) = Clip("标题$i","作者","封面","BV$i",aid = i.toLong(),
        cid = 30L + i, duration = 100, views = 300, mid = 2, info = "简介", tag = "科技",
        danmaku = 5, recommendationTrack = "track$i", videoAspect = 16f/9,
        linkTitles = mapOf("https://example.org" to "链接"))

    @Test fun twoScreensIncludePartialRowsAndAdaptToWidth() {
        assertEquals(20,twoScreenCount(1036,510,250,220,12))
        assertEquals(25,twoScreenCount(1296,510,250,220,12))
        assertEquals(0,twoScreenCount(0,0,0,0,12))
    }

    @Test fun restartPreservesCardsAndContinuesWithoutRepeats() {
        val saved = HomeRecommendations(listOf(card(3),card(1),card(2).copy(videoAspect = null,
            recommendationTrack = null)),2)
        val restored = requireNotNull(HomeRecommendations.decode(saved.encode()))
        assertEquals(saved,restored)
        assertTrue(recommendationPath(restored.nextIndex,true).contains("fresh_idx=2"))
        assertEquals(saved.cards + card(4),mergePage(Channel.HOME,2,restored.cards,listOf(card(1),card(4))))
        assertEquals(listOf(card(4)) + saved.cards,mergePage(Channel.HOME,1,restored.cards,listOf(card(4))))
    }

    @Test fun missingOrCorruptSnapshotsFallBackToNetwork() {
        for (raw in listOf(null,"","{","{}","""{"next":1,"cards":[]}""",HomeRecommendations(listOf(card(1)),0).encode())) {
            assertNull(HomeRecommendations.decode(raw))
        }
        assertNotEquals(viewingPreferences(1),viewingPreferences(2))
        assertNotEquals(viewingPreferences(0),viewingPreferences(1))
    }
}
