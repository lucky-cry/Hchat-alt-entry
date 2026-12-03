package h.Hchat.dexkit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 朋友圈视频 helper 唯一性判定回归：锚点不完整/候选不唯一时必须放弃定位。 */
class SnsVideoLocatorSupportTest {
    @Test
    fun uniqueCandidateIsSelected() {
        assertEquals("m1", SnsVideoLocatorSupport.selectSingleCandidate(true, listOf("m1")))
    }

    @Test
    fun missingOrAmbiguousCandidatesAreRejected() {
        assertNull(SnsVideoLocatorSupport.selectSingleCandidate(true, emptyList()))
        assertNull(SnsVideoLocatorSupport.selectSingleCandidate(true, listOf("m1", "m2")))
        assertNull(SnsVideoLocatorSupport.selectSingleCandidate(false, listOf("m1")))
        assertNull(SnsVideoLocatorSupport.selectSingleCandidate(false, emptyList()))
        assertNull(SnsVideoLocatorSupport.selectSingleCandidate<String>(true, null))
    }

    @Test
    fun rejectionReasonDescribesState() {
        assertNull(SnsVideoLocatorSupport.rejectionReason(true, 1))
        assertEquals(
            "anchorsComplete=false uniqueAnchoredCandidates=1",
            SnsVideoLocatorSupport.rejectionReason(false, 1)
        )
        assertEquals(
            "anchorsComplete=true uniqueAnchoredCandidates=2",
            SnsVideoLocatorSupport.rejectionReason(true, 2)
        )
    }
}
