package ink.tooru.bicobico.data

import android.content.SharedPreferences
import ink.tooru.bicobico.content.PlaybackOptions
import ink.tooru.bicobico.content.StereoDanmaku
import ink.tooru.bicobico.player.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

class TimelineSettingsTest {
    // Exercise the production preference keys and defaults without loading the Android framework.
    private fun preferences(): SharedPreferences {
        val values = mutableMapOf<String,Any?>()
        val editor = Proxy.newProxyInstance(javaClass.classLoader,arrayOf(SharedPreferences.Editor::class.java)) { proxy,method,args ->
            when {
                method.name.startsWith("put") -> values[args[0] as String] = args[1]
                method.name == "remove" -> values.remove(args[0] as String)
                method.name == "apply" -> return@newProxyInstance null
                else -> error(method.name)
            }
            proxy
        }
        return Proxy.newProxyInstance(javaClass.classLoader,arrayOf(SharedPreferences::class.java)) { _,method,args ->
            when {
                method.name == "edit" -> editor
                method.name.startsWith("get") -> values[args[0] as String] ?: args[1]
                else -> error(method.name)
            }
        } as SharedPreferences
    }

    @Test fun multiLineControlsAreEnabledByDefaultAndRemainUserSelectable() {
        val prefs = preferences()
        assertTrue(PlaybackOptions(prefs).multiLineControls)
        PlaybackOptions(prefs).changeControlStyle(false)
        assertFalse(PlaybackOptions(prefs).multiLineControls)
        PlaybackOptions(prefs).changeControlStyle(true)
        assertTrue(PlaybackOptions(prefs).multiLineControls)
    }

    @Test fun danmakuDefaultsApplyOnlyToUnsetPreferences() {
        val prefs = preferences()
        val opts = PlaybackOptions(prefs)
        assertTrue(opts.spatialDan)
        assertEquals(.8f,opts.alpha.floatValue,0f)
        assertEquals(21f,opts.font.floatValue,0f)
        assertEquals(6,opts.lines.intValue)
        opts.alpha.floatValue = .85f
        opts.font.floatValue = 23f
        opts.lines.intValue = 4
        opts.dan.value = false
        opts.save()
        val restored = PlaybackOptions(prefs)
        assertTrue(restored.spatialDan)
        assertEquals(.85f,restored.alpha.floatValue,0f)
        assertEquals(23f,restored.font.floatValue,0f)
        assertEquals(4,restored.lines.intValue)
        assertFalse(restored.convert)
        assertFalse(restored.dan.value)
        restored.spatialDan = false
        restored.save()
        assertFalse(PlaybackOptions(prefs).spatialDan)
    }

    @Test fun stereoDanmakuOnlyChangesTheDisplayedOpacity() {
        val prefs = preferences()
        val opts = PlaybackOptions(prefs)
        assertEquals(StereoDanmaku.KEEP,opts.stereoDanmaku)
        opts.alpha.floatValue = .7f
        opts.convert = true
        assertEquals(.7f,opts.danmakuOpacity(true),0f)
        opts.stereoDanmaku = StereoDanmaku.DIM
        repeat(3) {
            assertEquals(.35f,opts.danmakuOpacity(true),0f)
            assertEquals(.7f,opts.danmakuOpacity(false),0f)
        }
        opts.save()
        val reopened = PlaybackOptions(prefs)
        assertEquals(StereoDanmaku.DIM,reopened.stereoDanmaku)
        assertEquals(.7f,reopened.alpha.floatValue,0f)
        reopened.stereoDanmaku = StereoDanmaku.HIDE
        assertEquals(0f,reopened.danmakuOpacity(true),0f)
        reopened.save()
        val hidden = PlaybackOptions(prefs)
        assertTrue(hidden.dan.value)
        assertTrue(hidden.convert)
        assertEquals(StereoDanmaku.HIDE,hidden.stereoDanmaku)
        // Conversion can stop on playback failure while its saved switch stays on.
        assertEquals(.7f,hidden.danmakuOpacity(false),0f)
        hidden.resetStereo()
        assertEquals(StereoDanmaku.KEEP,hidden.stereoDanmaku)
        assertEquals(.7f,hidden.danmakuOpacity(true),0f)
    }

    @Test fun stereoDanmakuNeverEnablesDisabledCommentsOrRestoresStaleSettings() {
        val prefs = preferences()
        prefs.edit().putString("stereoDanmaku","unknown").putBoolean("dan",false).apply()
        val opts = PlaybackOptions(prefs)
        assertEquals(StereoDanmaku.KEEP,opts.stereoDanmaku)
        for (mode in StereoDanmaku.entries) {
            opts.stereoDanmaku = mode
            assertEquals(0f,opts.danmakuOpacity(true),0f)
            assertEquals(0f,opts.danmakuOpacity(false),0f)
        }
        opts.dan.value = true
        opts.stereoDanmaku = StereoDanmaku.DIM
        opts.alpha.floatValue = .15f
        assertEquals(.075f,opts.danmakuOpacity(true),0f)
        opts.alpha.floatValue = .9f
        assertEquals(.45f,opts.danmakuOpacity(true),0f)
        assertEquals(.9f,opts.danmakuOpacity(false),0f)
    }

    @Test fun stereoDefaultsOffAndRemembersExplicitChoice() {
        val prefs = preferences()
        val options = PlaybackOptions(prefs)
        assertFalse(options.convert)
        options.convert = true
        options.save()
        val restored = PlaybackOptions(prefs)
        assertTrue(restored.convert)
        restored.convert = false
        restored.save()
        assertFalse(PlaybackOptions(prefs).convert)
    }

    @Test fun retiredStereoChoiceDoesNotOverrideOptOutOrTuning() {
        for (mode in listOf("ORIGINAL","PLANE","FILL","COMBINED")) {
            val prefs = preferences()
            prefs.edit().putString("stereoMode",mode).putBoolean("stereo",false)
                .putFloat("stereoDisparity",.0131f).putFloat("stereoDepth",1.2f)
                .putFloat("stereoPop",-.1f).apply()
            val options = PlaybackOptions(prefs)
            options.save()
            assertNull(prefs.getString("stereoMode",null))
            val restored = PlaybackOptions(prefs)
            assertFalse(restored.convert)
            assertEquals(.0131f,restored.tuning.disparity,0f)
            assertEquals(1.2f,restored.tuning.depth,0f)
            assertEquals(-.1f,restored.tuning.pop,0f)
        }
    }

    @Test fun automaticTopBarIsDefaultAndReplacesControlsWithoutOverwritingOtherChoices() {
        val prefs = preferences()
        assertEquals(TopBarMode.AUTO,PlaybackOptions(prefs).timeline.top)
        prefs.edit().putString("topBar","CONTROLS").apply()
        val restored = PlaybackOptions(prefs)
        assertEquals(TopBarMode.AUTO,restored.timeline.top)
        restored.save()
        assertEquals("AUTO",prefs.getString("topBar",null))
        for (mode in TopBarMode.entries) {
            prefs.edit().putString("topBar",mode.name).apply()
            assertEquals(mode,PlaybackOptions(prefs).timeline.top)
        }
    }

    @Test fun labelSwitchPersistsIndependentlyOfTopBarMode() {
        val prefs = preferences()
        assertTrue(PlaybackOptions(prefs).showTopLabels)
        val chapter = VideoMark(MarkSource.UP,MarkKind.CHAPTER,0,80000,"启航")
        for (mode in TopBarMode.entries) {
            val options = PlaybackOptions(prefs)
            options.timeline = options.timeline.copy(top = mode)
            options.save()
            for (enabled in listOf(false,true)) {
                options.changeTopLabels(enabled)
                val restored = PlaybackOptions(prefs)
                assertEquals(enabled,restored.showTopLabels)
                assertEquals(mode,restored.timeline.top)
                val timeline = VideoTimeline(listOf(chapter),restored.timeline,100000)
                assertEquals(mode != TopBarMode.OFF,timeline.showTopBar)
                assertEquals(listOf(chapter),timeline.labelMarks)
            }
        }
    }

    @Test fun editingAndDisablingCommunitySourcesSurvivesReopeningAndMasterToggle() {
        val prefs = preferences()
        val options = PlaybackOptions(prefs)
        assertEquals(CommunitySource.builtIns,options.communitySources)
        val added = CommunitySource("备用",requireNotNull(sourceEndpoint("https://mirror.example.org")))
        options.changeCommunitySources(options.communitySources + added)
        val restored = PlaybackOptions(prefs)
        assertEquals(CommunitySource.builtIns + added,restored.communitySources)
        val edited = CommunitySource("自建",requireNotNull(sourceEndpoint("https://api.example.org/private")),false)
        restored.changeCommunitySources(listOf(edited,added))
        restored.timeline = restored.timeline.copy(community = SkipPolicy(enabled = true))
        restored.save()
        val reopened = PlaybackOptions(prefs)
        assertEquals(listOf(edited,added),reopened.communitySources)
        assertEquals(listOf(added.endpoint),enabledEndpoints(reopened.communitySources,reopened.timeline.community.enabled))
        reopened.changeCommunitySources(listOf(edited,added.copy(enabled = false)))
        assertTrue(enabledEndpoints(PlaybackOptions(prefs).communitySources,true).isEmpty())
        assertTrue(enabledEndpoints(options.communitySources,false).isEmpty())
    }

    @Test fun oldListsGetOnlyMissingNodesAndEditsAreNotRevertedOnNextLaunch() {
        val prefs = preferences()
        val primary = CommunitySource.default.copy(name = "原来的名称")
        val manual = CommunitySource.backup.copy(name = "手动添加",enabled = false)
        prefs.edit().putString("communitySources",encodeSources(listOf(primary,manual))).apply()
        val options = PlaybackOptions(prefs)
        assertEquals(5,options.communitySources.size)
        assertEquals(listOf(primary,manual),options.communitySources.take(2))
        assertEquals(listOf(primary),options.communitySources.filter { it.enabled })
        val replacement = CommunitySource("自建",requireNotNull(sourceEndpoint("https://mine.example.org")))
        val changed = options.communitySources.map { if (it == manual) replacement else it }
        options.changeCommunitySources(changed)
        assertEquals(changed,PlaybackOptions(prefs).communitySources)
        val disabled = encodeSources(listOf(primary.copy(enabled = false)))
        assertTrue(decodeSources(disabled,upgrade = true).none { it.enabled })
        val custom = decodeSources(encodeSources(listOf(replacement)),upgrade = true)
        assertEquals(listOf(replacement),custom.filter { it.enabled })
        assertFalse(custom.any { it.endpoint == primary.endpoint })
    }

    @Test fun communityDefaultsToNoActionAndPersistsEachModeIndependently() {
        val prefs = preferences()
        assertEquals(SkipMode.NONE,PlaybackOptions(prefs).timeline.community.mode)
        assertEquals(SkipMode.AUTO,PlaybackOptions(prefs).timeline.official.mode)
        prefs.edit().putBoolean("skipCommunity",true).putBoolean("skipCommunityAuto",true)
            .putBoolean("skipOfficialAuto",false).apply()
        assertEquals(SkipMode.NONE,PlaybackOptions(prefs).timeline.community.mode)
        prefs.edit().putBoolean("skipCommunityAuto",false).apply()
        val options = PlaybackOptions(prefs)
        assertEquals(SkipMode.REMIND,options.timeline.community.mode)
        for (mode in SkipMode.entries) {
            options.timeline = options.timeline.copy(community = SkipPolicy(true,mode,true,8))
            options.save()
            val saved = PlaybackOptions(prefs).timeline
            assertEquals(options.timeline.community,saved.community)
            assertEquals(SkipMode.REMIND,saved.official.mode)
        }
    }

    @Test fun officialNoActionPersistsIndependentlyOfCommunityMode() {
        val prefs = preferences()
        val options = PlaybackOptions(prefs)
        options.timeline = options.timeline.copy(
            official = SkipPolicy(true,SkipMode.NONE,true,8),
            community = SkipPolicy(true,SkipMode.REMIND),preferCommunity = true)
        options.save()
        assertEquals(options.timeline,PlaybackOptions(prefs).timeline)
    }

    @Test fun everySettingRoundTripsIndependently() {
        val prefs = preferences()
        val options = PlaybackOptions(prefs)
        assertEquals(TimelineOptions(),options.timeline)
        val chosen = TimelineOptions(chapters = false,top = TopBarMode.ALWAYS,
            official = SkipPolicy(false,SkipMode.REMIND,true,2),community = SkipPolicy(true,SkipMode.AUTO,false,12),
            preferCommunity = true,categories = setOf(MarkKind.OUTRO,MarkKind.HIGHLIGHT))
        options.timeline = chosen
        options.save()
        assertEquals(chosen,PlaybackOptions(prefs).timeline)
        options.timeline = chosen.copy(top = TopBarMode.OFF,categories = emptySet())
        options.save()
        assertEquals(options.timeline,PlaybackOptions(prefs).timeline)
    }

    @Test fun guestOrSyncOffGetsCurrentPartAndCloudReadsAreReusedOnlyForMatchingBvAndCid() = runBlocking {
        val first = Clip("视频","","","BVdemo",cid = 42)
        val requests = mutableListOf<String>()
        suspend fun load(part: Clip): JSONObject {
            requests += part.key
            return JSONObject("""{"view_points":[{"from":0,"to":60,"content":"${part.key}"}]}""")
        }
        val guest = chaptersFor(first,null,::load)
        val cached = PartChapters(first.bvid,first.cid,guest)
        assertSame(guest,chaptersFor(first,cached,::load))
        val second = first.copy(cid = 43)
        assertEquals(second.key,chaptersFor(second,cached,::load).single().title)
        val different = first.copy(bvid = "BVother")
        assertEquals(different.key,chaptersFor(different,cached,::load).single().title)
        assertTrue(chaptersFor(first.copy(room = 1),null,::load).isEmpty())
        assertEquals(listOf(first.key,second.key,different.key),requests)
    }
}
