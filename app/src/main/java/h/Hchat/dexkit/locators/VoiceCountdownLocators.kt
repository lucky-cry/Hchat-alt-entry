package h.Hchat.dexkit.locators

import h.Hchat.hooks.core.FeatureContext
import h.Hchat.utils.KavaReflector
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Method

/** 语音播放倒计时定位：微信语音播放器（MicroMsg.SceneVoicePlayer）的播放/停止入口。 */
internal object VoiceCountdownLocators {
    private const val START_ANCHOR = "start file name:[%s] speakerOn:[%b], isFullPath: %s, type: %s, userType: %s"

    data class VoicePlayerMembers(
        val start: Method,
        val stop: Method?,
        val pause: Method?,
        val resume: Method?
    )

    fun findVoicePlayerMembers(context: FeatureContext): VoicePlayerMembers? {
        val start = runCatching {
            context.dexKitBridge().findMethod(
                FindMethod().apply {
                    matcher(MethodMatcher().apply {
                        usingEqStrings("MicroMsg.SceneVoicePlayer", START_ANCHOR)
                    })
                }
            ).mapNotNull { data ->
                runCatching { data.getMethodInstance(context.hostClassLoader()) }.getOrNull()
            }.distinctBy { it.toGenericString() }
                .firstOrNull(::isStartMethod)
        }.getOrElse { null } ?: return null
        val owner = start.declaringClass
        val stop = KavaReflector.declaredMethods(owner).firstOrNull {
            it.name == "stop" && it.parameterTypes.contentEquals(arrayOf(java.lang.Boolean.TYPE)) &&
                it.returnType == Void.TYPE
        }
        val resume = KavaReflector.declaredMethods(owner).firstOrNull {
            it.name == "resume" && it.parameterTypes.isEmpty() &&
                it.returnType == java.lang.Boolean.TYPE
        }
        val pause = KavaReflector.declaredMethods(owner).firstOrNull {
            it.parameterTypes.contentEquals(arrayOf(java.lang.Boolean.TYPE)) &&
                it.returnType == java.lang.Boolean.TYPE && it.name != "stop"
        }
        return VoicePlayerMembers(start, stop, pause, resume)
    }

    private fun isStartMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return types.size == 4 &&
            types[0] == String::class.java &&
            types[1] == java.lang.Boolean.TYPE &&
            types[2] == java.lang.Boolean.TYPE &&
            types[3] == java.lang.Integer.TYPE
    }
}
