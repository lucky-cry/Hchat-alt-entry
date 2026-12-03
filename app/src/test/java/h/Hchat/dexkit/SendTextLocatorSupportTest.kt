package h.Hchat.dexkit

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 发文本定位纯逻辑回归：6 参优先/5 参回退、缓存版本与形状一致性、写缓存清理过期版本。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SendTextLocatorSupportTest {
    private class SixThenFive(
        a: String, b: String, c: Int, d: Int, e: Long
    ) {
        constructor(a: String, b: String, c: Int, d: Int, e: Long, f: String) : this(a, b, c, d, e)
    }

    private class FiveOnly(
        a: String, b: String, c: Int, d: Int, e: Any
    )

    @Test
    fun sixArgumentConstructorIsPreferred() {
        val found = SendTextLocatorSupport.findSendTextConstructor(SixThenFive::class.java, Long::class.javaPrimitiveType)
        assertNotNull(found)
        assertEquals(6, found!!.parameterCount)
        assertEquals(String::class.java, found.parameterTypes[5])
    }

    @Test
    fun fiveArgumentConstructorIsFallback() {
        val found = SendTextLocatorSupport.findSendTextConstructor(FiveOnly::class.java, Any::class.java)
        assertNotNull(found)
        assertEquals(5, found!!.parameterCount)
    }

    @Test
    fun invalidSourceArgsTypeReturnsNull() {
        assertNull(SendTextLocatorSupport.findSendTextConstructor(SixThenFive::class.java, String::class.java))
        assertNull(SendTextLocatorSupport.findSendTextConstructor(null, Long::class.javaPrimitiveType))
    }

    @Test
    fun requestApiValidityRequiresMatchingShape() {
        val messageClass = SixThenFive::class.java
        val longCtor = SendTextLocatorSupport.findSendTextConstructor(messageClass, Long::class.javaPrimitiveType)
        assertTrue(SendTextLocatorSupport.isRequestApiValid(messageClass, longCtor, null))
        assertFalse(SendTextLocatorSupport.isRequestApiValid(messageClass, null, null))
        assertFalse(SendTextLocatorSupport.isRequestApiValid(null, longCtor, null))
    }

    @Test
    fun cacheBecomesCurrentOnlyWithVersionResolvedAndValidShape() {
        val context: Context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("send_text_locator_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        assertFalse(SendTextLocatorSupport.isCacheCurrent(prefs, true))

        prefs.edit().apply {
            SendTextLocatorSupport.saveCache(this, true, true)
            commit()
        }
        assertTrue(SendTextLocatorSupport.isCacheCurrent(prefs, true))
        assertFalse("形状失效时缓存不可用", SendTextLocatorSupport.isCacheCurrent(prefs, false))

        prefs.edit().apply {
            SendTextLocatorSupport.saveCache(this, true, false)
            commit()
        }
        assertFalse(SendTextLocatorSupport.isCacheCurrent(prefs, true))
    }
}
