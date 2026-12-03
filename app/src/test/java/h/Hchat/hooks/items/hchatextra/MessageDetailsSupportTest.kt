package h.Hchat.hooks.items.hchatextra

import android.content.Context
import android.view.View
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 消息详情辅助逻辑回归：原生系统消息行过滤、绑定代次令牌。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MessageDetailsSupportTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @After
    fun tearDown() {
        MessageDetailsBindTokens.reset()
    }

    @Test
    fun nativeSystemMessageTypesAreNotShown() {
        listOf(
            10000, 10002, 570425393, 64, 603979825,
            889192497, 922746929, 268445456, 268445458,
            285222674, -1879048191, 1077936177
        ).forEach { type ->
            assertFalse("系统消息类型 $type 不应显示详情", MessageDetailsVisibility.shouldShow(type))
        }
    }

    @Test
    fun regularMessageTypesAreShown() {
        listOf(1, 3, 34, 43, 49, 1000, Int.MIN_VALUE, Int.MAX_VALUE).forEach { type ->
            assertTrue("普通类型 $type 应显示详情", MessageDetailsVisibility.shouldShow(type))
        }
    }

    @Test
    fun bindTokenIsStablePerRoot() {
        val root = View(context)
        val first = MessageDetailsBindTokens.token(root)
        assertSame(first, MessageDetailsBindTokens.token(root))
    }

    @Test
    fun isCurrentRequiresEnabledAndMatchingToken() {
        val root = View(context)
        val token = MessageDetailsBindTokens.token(root)
        assertTrue(MessageDetailsBindTokens.isCurrent(root, token, enabled = true))
        assertFalse(MessageDetailsBindTokens.isCurrent(root, token, enabled = false))
        assertFalse(MessageDetailsBindTokens.isCurrent(root, Any(), enabled = true))
        val otherRoot = View(context)
        assertFalse(MessageDetailsBindTokens.isCurrent(otherRoot, token, enabled = true))
    }

    @Test
    fun resetInvalidatesPreviousTokens() {
        val root = View(context)
        val token = MessageDetailsBindTokens.token(root)
        MessageDetailsBindTokens.reset()
        assertFalse(MessageDetailsBindTokens.isCurrent(root, token, enabled = true))
        val next = MessageDetailsBindTokens.token(root)
        assertTrue(MessageDetailsBindTokens.isCurrent(root, next, enabled = true))
    }
}
