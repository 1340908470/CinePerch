package ink.tooru.bicobico.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SubtitlesTest {
    @Test fun tracksUseHttpsAndIgnoreUnavailableEntries() {
        val data = JSONObject("""{"subtitle":{"subtitles":[
            {"lan":"ai-zh","lan_doc":"中文","subtitle_url":"//i.example.org/a?token=abc"},
            {"lan":"en","subtitle_url":"https://i.example.org/b"},
            {"subtitle_url":""},{"subtitle_url":"file:///sdcard/a"}
        ]}}""")
        assertEquals(listOf(SubtitleTrack("中文 · AI","https://i.example.org/a?token=abc","ai-zh"),
            SubtitleTrack("en","https://i.example.org/b","en")),subtitleTracks(data))
        assertTrue(subtitleTracks(JSONObject()).isEmpty())
    }

    @Test fun languagePreferenceSurvivesChangedUrlsAndTemporaryFallbacks() {
        val english = SubtitleTrack("English","url1","en")
        val chinese = SubtitleTrack("简体中文","url2","zh-Hans")
        val ai = SubtitleTrack("中文 · AI","url3","ai-zh")
        val tracks = listOf(english,chinese,ai)
        assertEquals(ai,tracks.preferredTrack("ai-zh"))
        assertEquals(chinese,tracks.dropLast(1).preferredTrack("ai-zh"))
        assertEquals(english,tracks.preferredTrack("ja"))
        assertEquals(english,tracks.preferredTrack(""))
        assertNull(emptyList<SubtitleTrack>().preferredTrack("en"))
    }

    @Test fun seekAcrossOverlapsGapsAndInvalidLines() {
        val timeline = SubtitleTimeline(subtitleCues(JSONObject("""{"body":[
            {"from":2,"to":3,"content":"B"},
            {"from":1.125,"to":4,"content":"A"},
            {"from":5,"to":6,"content":"C"},
            {"from":1,"to":1,"content":"bad"},
            {"to":5,"content":"bad"},{"from":0,"to":10,"content":null}
        ]}""")))
        assertEquals("",timeline.at(1124))
        assertEquals("A",timeline.at(1125))
        assertEquals("A\nB",timeline.at(2000))
        assertEquals("A",timeline.at(3000))
        assertEquals("",timeline.at(4000))
        assertEquals("C",timeline.at(5000))
        assertEquals("",timeline.at(6000))
        assertEquals("A\nB",timeline.at(2500))
    }
}
