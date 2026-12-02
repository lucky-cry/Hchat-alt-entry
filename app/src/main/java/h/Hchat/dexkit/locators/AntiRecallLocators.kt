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

    /** WeChat 把 `sysmsg` 写入消息库的入口；用于按 WeKit 方案拦截撤回系统消息。 */
    fun findSysMsgInsertMethods(context: FeatureContext): List<MethodData> =
        find(
            context,
            MethodMatcher().usingStrings(
                listOf(
                    "will insert sysmsg from:",
                    "content null, cannot to insert sysmsg!",
                    "failed to insert sysmsg",
                    "sysmsg inserted"
                )
            )
        )

    private fun find(context: FeatureContext, matcher: MethodMatcher): List<MethodData> =
        DexLocate.guard(
            "AntiRecallLocators",
            context.dexKitBridge().findMethod(FindMethod().apply { matcher(matcher) })
        )
}
