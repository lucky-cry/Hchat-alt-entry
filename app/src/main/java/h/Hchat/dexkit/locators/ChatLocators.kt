package h.Hchat.dexkit.locators

import h.Hchat.hooks.core.FeatureContext
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Method

/** 聊天列表/消息行相关的 DexKit 定位。 */
internal object ChatLocators {
    fun findMethodsByStrings(context: FeatureContext, vararg strings: String): List<Method> =
        methods(context, MethodMatcher().usingStrings(strings.toList()))

    fun findMethodsByExactStrings(context: FeatureContext, vararg strings: String): List<Method> =
        methods(context, MethodMatcher().usingEqStrings(*strings))

    fun findMethodDataByExactStrings(
        context: FeatureContext,
        vararg strings: String
    ): List<MethodData> =
        methodData(context, MethodMatcher().usingEqStrings(*strings))

    /** 聊天消息行绑定入口（MicroMsg.MvvmChattingItem [onBindView]）。 */
    fun findChattingItemBindMethods(context: FeatureContext): List<Method> =
        methods(
            context,
            MethodMatcher().usingStrings(listOf("MicroMsg.MvvmChattingItem", "[onBindView]"))
        )

    private fun methods(context: FeatureContext, matcher: MethodMatcher): List<Method> =
        methodData(context, matcher).mapNotNull { data ->
            runCatching { data.getMethodInstance(context.hostClassLoader()) }.getOrNull()
        }

    private fun methodData(context: FeatureContext, matcher: MethodMatcher): List<MethodData> =
        context.dexKitBridge().findMethod(FindMethod().apply { matcher(matcher) })
}
