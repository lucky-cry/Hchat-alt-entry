package h.Hchat.dexkit.locators

import h.Hchat.hooks.core.FeatureContext
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData

/** 消息详情（红包时间、聊天消息绑定等）相关的 DexKit 定位。 */
internal object MessageDetailsLocators {
    fun findRedPacketTimeFormatter(context: FeatureContext): List<MethodData> =
        query(
            context,
            FindMethod().apply {
                searchPackages("com.tencent.mm.plugin.luckymoney.model")
                matcher(MethodMatcher().apply { usingStrings(listOf("HH:mm")) })
            }
        )

    fun findMethodByStrings(
        context: FeatureContext,
        strings: List<String>,
        searchPackage: String?
    ): List<MethodData> =
        query(
            context,
            FindMethod().apply {
                if (!searchPackage.isNullOrBlank()) searchPackages(searchPackage)
                matcher(MethodMatcher().apply { usingStrings(strings) })
            }
        )

    fun findMethodsInClass(
        context: FeatureContext,
        clazz: Class<*>,
        strings: List<String>
    ): List<MethodData> =
        query(
            context,
            FindMethod().apply {
                matcher(
                    MethodMatcher().apply {
                        declaredClass(clazz.name)
                        usingStrings(strings)
                    }
                )
            }
        )

    private fun query(context: FeatureContext, query: FindMethod): List<MethodData> =
        DexLocate.guard("MessageDetailsLocators", context.dexKitBridge().findMethod(query))
}
