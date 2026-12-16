package ink.tooru.bicobico.data

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import org.junit.Assert.*
import org.junit.Test

class CommunitySourcesTest {
    @Test fun defaultPairUsesOnlyOneLookupGroupAndMirrorsAreOptIn() {
        val sources = decodeSources(null)
        assertEquals(listOf("bsb.prts.cc","bsb.mugendaimewtype.com","120-25-171-215.sslip.io",
            "bsb.958008.xyz","bsb.nekoha149.dpdns.org"),sources.map { it.endpoint.host })
        assertTrue(sources.all { it.endpoint.isHttps && it.endpoint.encodedPath == "/api/skipSegments" })
        val primary = sources[0].endpoint
        val backup = sources[1].endpoint
        val mirror = sources[2].endpoint
        assertTrue(lookupGroups(enabledEndpoints(sources,false)).isEmpty())
        assertEquals(listOf(listOf(primary,backup)),lookupGroups(enabledEndpoints(sources,true)))
        assertEquals(listOf(listOf(backup)),lookupGroups(enabledEndpoints(sources.drop(1),true)))
        assertEquals(listOf(listOf(primary)),lookupGroups(listOf(primary)))
        assertEquals(listOf(listOf(primary,backup),listOf(mirror)),lookupGroups(listOf(backup,primary,mirror)))
    }

    @Test fun fallbackIsOnlyContactedAfterFailureAndNotForAnEmptyResult() = runBlocking {
        val pair = lookupGroups(enabledEndpoints(CommunitySource.builtIns,true)).single()
        val calls = mutableListOf<HttpUrl>()
        val marks = listOf(VideoMark(MarkSource.COMMUNITY,MarkKind.INTRO,0,90000))
        for (answer in listOf(marks,emptyList())) {
            calls.clear()
            assertEquals(answer,CommunityLookup.load(pair) { calls.add(it); answer })
            assertEquals(pair.take(1),calls)
        }
        calls.clear()
        assertEquals(marks,CommunityLookup.load(pair) { calls.add(it); if (it == pair.first()) null else marks })
        assertEquals(pair,calls)
        calls.clear()
        assertTrue(CommunityLookup.load(pair) { calls.add(it); null }.isEmpty())
        assertEquals(pair,calls)
    }

    @Test fun normalizeServiceAddressesAndRejectDuplicatesWithoutReEnablingThem() {
        val original = CommunitySource.default
        for (input in listOf("https://BSB.prts.cc:443/", "https://bsb.prts.cc/api",
                "https://bsb.prts.cc/api/skipSegments/")) {
            assertEquals(original.endpoint,sourceEndpoint(input))
        }
        val disabled = original.copy(enabled = false)
        assertEquals(listOf(disabled),decodeSources(encodeSources(listOf(disabled,original))))
        assertTrue(decodeSources("[]").isEmpty())
        assertTrue(decodeSources("broken").isEmpty())
        for (bad in listOf("", "http://example.org", "https://", "https://user@example.org",
            "https://test.example.org?token=value", "https://example.org/#part", "https://host name")) {
            assertNull(bad,sourceEndpoint(bad))
        }
    }

    @Test fun customServiceUsesSamePrivateRequestWithItsOwnPrefix() {
        val endpoint = requireNotNull(sourceEndpoint("https://example.org:8443/bsb/"))
        val request = CommunityLookup.request("BV1xx411c7mD",endpoint)
        assertEquals("example.org",request.url.host)
        assertEquals(8443,request.url.port)
        assertEquals("/bsb/api/skipSegments/4df8",request.url.encodedPath)
        assertFalse(request.url.toString().contains("BV1xx411c7mD"))
        assertEquals(0,request.headers.size)
        assertEquals(setOf("actionTypes","categories"),request.url.queryParameterNames)
    }

    @Test fun conflictingMarkersUseFirstSourceAndMissingCategoriesAreFilled() {
        val op = VideoMark(MarkSource.COMMUNITY,MarkKind.INTRO,0,90000)
        val ad = VideoMark(MarkSource.COMMUNITY,MarkKind.SPONSOR,130000,160000)
        val next = ad.copy(start = 160000,end = 185000)
        val ed = VideoMark(MarkSource.COMMUNITY,MarkKind.OUTRO,600000,690000)
        val second = listOf(op.copy(end = 80000),ad.copy(start = 131000),next,ed)
        assertEquals(listOf(op,ad,next,ed),mergeCommunityMarks(listOf(listOf(op,ad),emptyList(),second)))
        assertEquals(second,mergeCommunityMarks(listOf(emptyList(),second)))
        assertEquals(listOf(ad),mergeCommunityMarks(listOf(listOf(ad),listOf(ad))))
        assertTrue(mergeCommunityMarks(emptyList()).isEmpty())
    }
}
