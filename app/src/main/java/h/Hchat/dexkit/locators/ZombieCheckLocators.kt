package h.Hchat.dexkit.locators

import h.Hchat.hooks.core.FeatureContext
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData

/** 僵尸粉检测相关的 DexKit 定位。 */
internal object ZombieCheckLocators {
    fun findRemittanceGen(context: FeatureContext): List<MethodData> =
        find(
            context,
            MethodMatcher().apply {
                usingEqStrings(
                    "Micromsg.NetSceneTenpayRemittanceGen",
                    "receiver_openid",
                    "placeorder_attach"
                )
            }
        )

    fun findClearRecordDelete(context: FeatureContext): List<MethodData> =
        find(
            context,
            MethodMatcher().apply {
                usingEqStrings(
                    "MicroMsg.DeleteContactService",
                    "delete contact %s isClearRecord:%s"
                )
            }
        )

    fun findLegacyDelete(context: FeatureContext): List<MethodData> =
        find(
            context,
            MethodMatcher().apply {
                usingEqStrings("MicroMsg.DeleteContactService", "delete contact %s")
            }
        )

    private fun find(context: FeatureContext, matcher: MethodMatcher): List<MethodData> =
        DexLocate.guard(
            "ZombieCheckLocators",
            context.dexKitBridge().findMethod(FindMethod().apply { matcher(matcher) })
        )
}
