package h.Hchat.dexkit.locators

import h.Hchat.hooks.core.FeatureContext
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Method

/** 微信原生群发助手相关的 DexKit 定位。 */
internal object MassSendLocators {
    fun findNetSceneMasSendAnchors(context: FeatureContext): List<Method> {
        val methods = DexLocate.guard(
            "MassSendLocators",
            context.dexKitBridge().findMethod(
                FindMethod().apply {
                    matcher(MethodMatcher().apply { usingStrings(listOf("MicroMsg.NetSceneMasSend")) })
                }
            )
        ).mapNotNull { runCatching { it.getMethodInstance(context.hostClassLoader()) }.getOrNull() }
        return methods
    }

    fun findMassSendFooterEvent(context: FeatureContext): List<MethodData> =
        DexLocate.guard(
            "MassSendLocators",
            context.dexKitBridge().findMethod(
                FindMethod().apply {
                    matcher(
                        MethodMatcher().apply { usingStrings(listOf("MicroMsg.MassSendFooterEventImpl")) }
                    )
                }
            )
        )
}
