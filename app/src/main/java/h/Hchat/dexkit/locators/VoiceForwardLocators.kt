package h.Hchat.dexkit.locators

import h.Hchat.hooks.core.FeatureContext
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Method

/** 语音转发相关的 DexKit 定位。 */
internal object VoiceForwardLocators {
    const val FAVORITE_TOP_SEARCH_CLICK_ANCHOR =
        "FavTopSearchUIC\$initOnItemClickListener\$1"

    fun findFavoriteTopSearchClick(context: FeatureContext): List<Method> =
        methods(
            context,
            FindMethod().apply {
                matcher(
                    MethodMatcher().apply {
                        usingStrings(listOf(FAVORITE_TOP_SEARCH_CLICK_ANCHOR))
                    }
                )
            }
        )

    fun findVoiceClickCandidates(context: FeatureContext): List<Method> =
        methods(
            context,
            FindMethod().apply {
                matcher(
                    MethodMatcher().apply {
                        usingStrings(
                            listOf("ChattingItemVoice", "Retr_Msg_content", "Retr_Msg_Type")
                        )
                    }
                )
            }
        )

    fun findFavoriteDataPathMethods(context: FeatureContext, dataClass: Class<*>): List<Method> =
        methods(
            context,
            FindMethod().apply {
                matcher(
                    MethodMatcher().apply {
                        returnType("java.lang.String")
                        paramTypes(dataClass.name)
                    }
                )
            }
        )

    private fun methods(context: FeatureContext, query: FindMethod): List<Method> =
        DexLocate.guard("VoiceForwardLocators", context.dexKitBridge().findMethod(query))
            .mapNotNull { runCatching { it.getMethodInstance(context.hostClassLoader()) }.getOrNull() }
}
