package h.Hchat.dexkit.locators

import h.Hchat.hooks.core.FeatureContext
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Method

/** 滑动引用相关的 DexKit 定位。 */
internal object QuoteLocators {
    /** 微信消息重发页。 */
    const val MSG_RETRANSMIT_UI = "com.tencent.mm.ui.transmit.MsgRetransmitUI"

    fun findRetransmitDoneCandidates(context: FeatureContext): List<Method> =
        methods(
            context,
            FindMethod().apply {
                matcher(
                    MethodMatcher().apply {
                        declaredClass(MSG_RETRANSMIT_UI)
                        usingStrings(listOf("sendResult", "SendMsgUsernames"))
                    }
                )
            }
        )

    fun findMethodsByStrings(context: FeatureContext, vararg strings: String): List<Method> =
        methods(
            context,
            FindMethod().apply {
                matcher(MethodMatcher().apply { usingStrings(strings.toList()) })
            }
        )

    fun findSupportOnKeyCandidates(context: FeatureContext): List<Method> =
        methods(
            context,
            FindMethod().apply {
                matcher(
                    MethodMatcher().apply {
                        name("onKey")
                        usingEqStrings("ChatFooterKtHelper", "supportAutoComplete err")
                    }
                )
            }
        )

    fun findQuoteClearByStrings(
        context: FeatureContext,
        chatFooterClass: String,
        vararg strings: String
    ): List<Method> =
        methods(
            context,
            FindMethod().apply {
                matcher(
                    MethodMatcher().apply {
                        declaredClass(chatFooterClass)
                        returnType("void")
                        paramTypes("boolean", "boolean")
                        usingEqStrings(*strings)
                    }
                )
            }
        )

    fun findInvalidQuoteIdCandidates(context: FeatureContext): List<Method> =
        methods(
            context,
            FindMethod().apply {
                matcher(MethodMatcher().apply { usingStrings(listOf("invalid quote msg id")) })
            }
        )

    private fun methods(context: FeatureContext, query: FindMethod): List<Method> =
        DexLocate.guard("QuoteLocators", context.dexKitBridge().findMethod(query))
            .mapNotNull { runCatching { it.getMethodInstance(context.hostClassLoader()) }.getOrNull() }
}
