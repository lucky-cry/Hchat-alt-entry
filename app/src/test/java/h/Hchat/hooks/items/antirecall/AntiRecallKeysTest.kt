package h.Hchat.hooks.items.antirecall

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 撤回键计算回归：id 顺序、去重、非正数过滤、存储键格式。 */
class AntiRecallKeysTest {
    @Test
    fun lookupIdsKeepsOrderAndDropsNonPositiveIds() {
        assertEquals(listOf(11L, 22L, 33L), AntiRecallKeys.lookupIds(22L, 11L, 33L))
        assertEquals(listOf(22L), AntiRecallKeys.lookupIds(22L, 0L, 0L))
        assertEquals(listOf(22L, 33L), AntiRecallKeys.lookupIds(22L, -1L, 33L))
        assertEquals(emptyList<Long>(), AntiRecallKeys.lookupIds(0L, 0L, 0L))
    }

    @Test
    fun lookupIdsDeduplicatesSameId() {
        assertEquals(listOf(22L), AntiRecallKeys.lookupIds(22L, 22L, 22L))
    }

    @Test
    fun recallKeysAlwaysContainSvrIdAndUseTalkerPrefix() {
        val keys = AntiRecallKeys.recallKeys("wxid_a", 22L, 11L, 33L)
        assertEquals(listOf("wxid_a:11", "wxid_a:22", "wxid_a:33"), keys.toList())
        assertTrue("自撤回只有 svrId 时也要记录", "wxid_a:22" in AntiRecallKeys.recallKeys("wxid_a", 22L, 0L, 0L))
    }

    @Test
    fun encodeMatchesRecallKeyFormat() {
        assertEquals("wxid_a:42", AntiRecallKeys.encode("wxid_a", 42L))
    }
}
