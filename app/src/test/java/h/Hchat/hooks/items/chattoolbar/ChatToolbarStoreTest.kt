package h.Hchat.hooks.items.chattoolbar

import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 聊天工具栏设置存储回归：默认值、保存/读取、顺序与启用集合。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChatToolbarStoreTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        h.Hchat.preferences.HchatStorage.preferences(context, ChatToolbarSettings.PREFS_NAME).edit().clear().commit()
    }

    @After
    fun tearDown() {
        h.Hchat.preferences.HchatStorage.preferences(context, ChatToolbarSettings.PREFS_NAME).edit().clear().commit()
    }

    @Test
    fun defaultsAreStable() {
        assertFalse(ChatToolbarSettings.enabled(context))
        assertEquals(ChatToolbarDisplayMode.ICON_AND_TEXT, ChatToolbarSettings.displayMode(context))
        assertEquals(ChatToolbarTools.all.map { it.id }, ChatToolbarSettings.order(context))
        assertEquals(ChatToolbarTools.defaultEnabledIds, ChatToolbarSettings.enabledIds(context))
    }

    @Test
    fun saveAndReload() {
        val order = listOf("file", "album") + ChatToolbarTools.all.map { it.id }.filterNot { it in setOf("file", "album") }
        val enabledIds = setOf("file", "album", "camera")
        assertTrue(
            ChatToolbarSettings.save(
                context,
                enabled = true,
                displayMode = ChatToolbarDisplayMode.TEXT_ONLY,
                order = order,
                enabledIds = enabledIds
            )
        )
        assertTrue(ChatToolbarSettings.enabled(context))
        assertEquals(ChatToolbarDisplayMode.TEXT_ONLY, ChatToolbarSettings.displayMode(context))
        assertEquals(order, ChatToolbarSettings.order(context))
        assertEquals(enabledIds, ChatToolbarSettings.enabledIds(context))
    }

    @Test
    fun visibleToolsHonorOrderAndEnabled() {
        ChatToolbarSettings.save(
            context,
            enabled = true,
            displayMode = ChatToolbarDisplayMode.ICON_ONLY,
            order = listOf("file", "album") + ChatToolbarTools.all.map { it.id }.filterNot { it in setOf("file", "album") },
            enabledIds = setOf("file", "album")
        )
        val visible = ChatToolbarSettings.visibleTools(context)
        assertEquals(listOf("file", "album"), visible.map { it.id })
        assertEquals(listOf("文件", "相册"), visible.map { it.label })
    }

    @Test
    fun invalidPrefsAreNormalized() {
        h.Hchat.preferences.HchatStorage.preferences(context, ChatToolbarSettings.PREFS_NAME).edit()
            .putString(ChatToolbarSettings.KEY_ORDER, "bad,file")
            .putString(ChatToolbarSettings.KEY_ENABLED_ITEMS, "bad,file")
            .apply()
        assertEquals("file", ChatToolbarSettings.order(context).first())
        assertEquals(setOf("file"), ChatToolbarSettings.enabledIds(context))
        assertEquals(listOf("file"), ChatToolbarSettings.visibleTools(context).map { it.id })
    }

    @Test
    fun quickRepliesRoundTrip() {
        assertTrue(ChatToolbarSettings.quickReplies(context).isEmpty())
        val replies = listOf("收到", "稍后回复，有逗号,和换行\n第二行")
        assertTrue(ChatToolbarSettings.saveQuickReplies(context, replies))
        assertEquals(replies, ChatToolbarSettings.quickReplies(context))
    }

    @Test
    fun quickRepliesSupportLegacyLineFormat() {
        h.Hchat.preferences.HchatStorage.preferences(context, ChatToolbarSettings.PREFS_NAME).edit()
            .putString(ChatToolbarSettings.KEY_QUICK_REPLIES, "第一行\n第二行\n")
            .commit()
        assertEquals(listOf("第一行", "第二行"), ChatToolbarSettings.quickReplies(context))
    }
}
