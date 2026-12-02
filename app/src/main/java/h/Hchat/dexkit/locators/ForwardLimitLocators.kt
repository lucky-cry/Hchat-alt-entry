package h.Hchat.dexkit.locators

import h.Hchat.hooks.core.FeatureContext
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Method

/** 转发数量限制相关的 DexKit 定位。 */
internal object ForwardLimitLocators {
    fun findSelectConversationLimit(
        context: FeatureContext,
        clazzName: String,
        key: String
    ): List<Method> =
        methods(
            context,
            FindMethod().apply {
                matcher(
                    MethodMatcher().apply {
                        declaredClass(clazzName)
                        usingEqStrings(key)
                    }
                )
            }
        )

    fun findForwardLimitAnchors(
        context: FeatureContext,
        vararg keys: String
    ): List<Method> =
        methods(
            context,
            FindMethod().apply {
                matcher(MethodMatcher().apply { usingEqStrings(*keys) })
            }
        )

    private fun methods(context: FeatureContext, query: FindMethod): List<Method> =
        DexLocate.guard("ForwardLimitLocators", context.dexKitBridge().findMethod(query))
            .mapNotNull { runCatching { it.getMethodInstance(context.hostClassLoader()) }.getOrNull() }
}
