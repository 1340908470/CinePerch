package ink.tooru.bicobico.data

import org.junit.Assert.*
import org.junit.Test

class CommunitySourcesTest {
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
