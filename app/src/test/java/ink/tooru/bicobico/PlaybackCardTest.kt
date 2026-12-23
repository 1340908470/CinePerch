package ink.tooru.bicobico.content

import ink.tooru.bicobico.data.Clip
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackCardTest {
    private val item = Clip("旅行记录","小林","","BV123",mid = 42)

    @Test fun videoAndHistoryUseTheSamePlaybackAction() {
        assertEquals("播放视频，旅行记录",item.playbackLabel())
        assertEquals(item.playbackLabel(),item.copy(localHistory = true,historyMs = 1234).playbackLabel())
    }

    @Test fun roomAndSeriesCardsAnnounceWhatWillOpen() {
        assertEquals("进入直播间，旅行记录",item.copy(room = 5).playbackLabel())
        assertEquals("播放番剧，旅行记录",item.copy(season = 5).playbackLabel())
        assertEquals("播放番剧，旅行记录",item.copy(episode = 7).playbackLabel())
        assertEquals("播放影视，旅行记录",item.copy(season = 5,episode = 7,cinema = true).playbackLabel())
    }

    @Test fun emptyTitleUsesAuthorWithoutTurningItIntoAProfileLink() {
        assertEquals("进入直播间，小林",item.copy(room = 5,title = "").playbackLabel())
        assertEquals("播放视频",item.copy(title = " ", author = "").playbackLabel())
    }
}
