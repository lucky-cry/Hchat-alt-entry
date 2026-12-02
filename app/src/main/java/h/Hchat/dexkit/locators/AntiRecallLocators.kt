package h.Hchat.dexkit.locators

import h.Hchat.hooks.core.FeatureContext
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData

/** 防撤回相关的 DexKit 定位。业务判定留在调用方。 */
internal object AntiRecallLocators {
    fun findMsgProcessingClear(context: FeatureContext): List<MethodData> =
        find(
            context,
            MethodMatcher().usingStrings(
                listOf(
                    "MicroMsg.MsgProcessingManager",
                    "chris: can not parse from mmkv data!"
                )
            )
        )

    fun findLegacyRevokeScene(context: FeatureContext): List<MethodData> =
        find(
            context,
            MethodMatcher().usingStrings(
                listOf(
                    "MicroMsg.NetSceneRevokeMsg",
                    "[oneliang][doSceneEnd.revokeMsg]",
                    "cannot find the msg:%d after revoke."
                )
            )
        )

    fun findRevokeEntries(context: FeatureContext, strings: Array<out String>): List<MethodData> =
        find(context, MethodMatcher().usingStrings(strings.toList()))

    private fun find(context: FeatureContext, matcher: MethodMatcher): List<MethodData> =
        DexLocate.guard(
            "AntiRecallLocators",
            context.dexKitBridge().findMethod(FindMethod().apply { matcher(matcher) })
        )
}
