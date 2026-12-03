package h.Hchat.hooks.items.conversationgroup

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 原始 parentRef 持久化回归：按账号隔离、覆盖、清空与缺省读取。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ConversationGroupParentRestoreStoreTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private fun prefs() = context.getSharedPreferences("parent_restore_test", Context.MODE_PRIVATE)

    @Test
    fun saveAndLoadRoundTrip() {
        val prefs = prefs()
        ConversationGroupParentRestoreStore.save(prefs, "wxid_a", mapOf("t1" to "p1", "t2" to "p2"))
        assertEquals(mapOf("t1" to "p1", "t2" to "p2"), ConversationGroupParentRestoreStore.load(prefs, "wxid_a"))
    }

    @Test
    fun accountsAreIsolated() {
        val prefs = prefs()
        ConversationGroupParentRestoreStore.save(prefs, "wxid_a", mapOf("t1" to "p1"))
        ConversationGroupParentRestoreStore.save(prefs, "wxid_b", mapOf("t9" to "p9"))
        assertEquals(mapOf("t1" to "p1"), ConversationGroupParentRestoreStore.load(prefs, "wxid_a"))
        assertEquals(mapOf("t9" to "p9"), ConversationGroupParentRestoreStore.load(prefs, "wxid_b"))
        assertTrue(ConversationGroupParentRestoreStore.load(prefs, "wxid_c").isEmpty())
    }

    @Test
    fun saveOverwritesPreviousValues() {
        val prefs = prefs()
        ConversationGroupParentRestoreStore.save(prefs, "wxid_a", mapOf("t1" to "p1", "t2" to "p2"))
        ConversationGroupParentRestoreStore.save(prefs, "wxid_a", mapOf("t1" to "p9"))
        assertEquals(mapOf("t1" to "p9"), ConversationGroupParentRestoreStore.load(prefs, "wxid_a"))
    }

    @Test
    fun emptyMapRemovesOnlyThatAccount() {
        val prefs = prefs()
        ConversationGroupParentRestoreStore.save(prefs, "wxid_a", mapOf("t1" to "p1"))
        ConversationGroupParentRestoreStore.save(prefs, "wxid_b", mapOf("t2" to "p2"))
        ConversationGroupParentRestoreStore.save(prefs, "wxid_a", emptyMap())
        assertTrue(ConversationGroupParentRestoreStore.load(prefs, "wxid_a").isEmpty())
        assertEquals(mapOf("t2" to "p2"), ConversationGroupParentRestoreStore.load(prefs, "wxid_b"))
    }

    @Test
    fun blankPrefsLoadAsEmpty() {
        assertTrue(ConversationGroupParentRestoreStore.load(prefs(), "wxid_a").isEmpty())
    }
}
