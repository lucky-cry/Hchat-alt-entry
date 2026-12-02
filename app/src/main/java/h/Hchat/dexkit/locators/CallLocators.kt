package h.Hchat.dexkit.locators

import h.Hchat.hooks.core.FeatureContext
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData

/** 通话铃声与通话媒体限制相关的 DexKit 定位。 */
internal object CallLocators {
    val DIRECTION_ANCHOR_GROUPS = listOf(
        arrayOf(
            "MicroMsg.VoIP.VoIPAudioManager",
            "continuePlayStartRing username:",
            "isOutCall",
            "scene",
            "start"
        ),
        arrayOf(
            "startRing() called with: username = ",
            "isOutCall",
            "isSpeakOn",
            "seekStartMs",
            "scene",
            "start"
        )
    )

    val CORE_START_ANCHORS = arrayOf(
        "MicroMsg.VoIPMP.CoreV2",
        "startRing() called with: username = ",
        ", roomType = ",
        ", roomRole = "
    )

    val MULTI_TALK_ROUTE_ANCHORS = arrayOf(
        "MicroMsg.MT.MultiTalkAudioManager",
        "requestAudioDeviceToStartRing but waitting the bt connected",
        "requestAudioDeviceToStartRing ignore bluetooth or not bt plug"
    )

    val RINGTONE_FALLBACK_ANCHORS = listOf(
        "onStartRing, currentState: %s",
        "startRing() called with: username = "
    )

    const val DEVICE_OCCUPY_TAG = "MicroMsg.DeviceOccupy"
    const val CHATTING_VIEWITEMS_PREFIX = "com.tencent.mm.ui.chatting.viewitems."
    const val VOIP_DEVICE_EVENT_CLASS =
        "com.tencent.mm.autogen.events.VoipCheckIsDeviceUsingEvent"

    val DEVICE_OCCUPY_ANCHORS = listOf(
        "isMultiTalking",
        "isCameraUsing",
        "isVoiceUsing",
        "checkAppBrandVoiceUsingAndShowToast isVoiceUsing:%b, isCameraUsing:%b"
    )

    fun findDirectionCandidates(
        context: FeatureContext,
        anchors: Array<out String>
    ): List<MethodData> =
        query(
            context,
            FindMethod().apply {
                matcher(MethodMatcher().apply { usingEqStrings(*anchors) })
            }
        )

    fun findRingtoneFallbackCandidates(
        context: FeatureContext,
        anchor: String
    ): List<MethodData> =
        query(
            context,
            FindMethod().apply {
                matcher(MethodMatcher().apply { usingEqStrings(anchor) })
            }
        )

    fun findMultiTalkRouteCandidates(context: FeatureContext): List<MethodData> =
        query(
            context,
            FindMethod().apply {
                matcher(MethodMatcher().apply { usingEqStrings(*MULTI_TALK_ROUTE_ANCHORS) })
            }
        )

    fun findCoreStartCandidates(context: FeatureContext): List<MethodData> =
        query(
            context,
            FindMethod().apply {
                matcher(MethodMatcher().apply { usingEqStrings(*CORE_START_ANCHORS) })
            }
        )

    fun findDeviceOccupyCandidates(
        context: FeatureContext,
        anchor: String
    ): List<MethodData> =
        query(
            context,
            FindMethod().apply {
                matcher(MethodMatcher().apply { usingEqStrings(DEVICE_OCCUPY_TAG, anchor) })
            }
        )

    fun findVoicePlaybackGuardCandidates(context: FeatureContext): List<MethodData> =
        query(
            context,
            FindMethod().apply {
                matcher(
                    MethodMatcher().apply {
                        declaredClass(CHATTING_VIEWITEMS_PREFIX, StringMatchType.StartsWith)
                        addInvoke(
                            MethodMatcher().apply {
                                declaredClass(VOIP_DEVICE_EVENT_CLASS)
                                name("<init>")
                                paramTypes()
                            }
                        )
                    }
                )
            }
        )

    private fun query(context: FeatureContext, query: FindMethod): List<MethodData> =
        DexLocate.guard("CallLocators", context.dexKitBridge().findMethod(query))
}
