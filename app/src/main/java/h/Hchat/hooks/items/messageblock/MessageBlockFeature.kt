package h.Hchat.hooks.items.messageblock

import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.event.Events
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.api.model.WeChatParsedMessage
import h.Hchat.hooks.core.BaseFeature
import h.Hchat.hooks.core.DexInstallScheduler
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.hooks.items.keywordnotify.KeywordNotificationRuntime
import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector
import java.lang.reflect.Method

class MessageBlockFeature : BaseFeature() {
    @Volatile private var installed = false

    override fun featureId(): String = ID

    override fun name(): String = "屏蔽消息"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(MessageBlockSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        DexInstallScheduler.schedule(ID, name(), stage = DexInstallScheduler.Stage.WARMUP) {
            installBlockHook(context)
        }
    }

    private fun installBlockHook(context: FeatureContext): Boolean {
        if (installed) return true
        val parser = WeChatApis.messageParser() ?: return false
        val classes = context.dexFinder().addMsgClasses
        if (classes.isNullOrEmpty()) return false

        var count = 0
        for (clazz in classes) {
            for (method in KavaReflector.declaredMethods(clazz)) {
                if (method.returnType != Void.TYPE) continue
                val addMsgArgIndexes = addMsgArgIndexes(method, parser)
                if (addMsgArgIndexes.isEmpty()) continue
                HookRegistry.get().hook(method, object : HookCallback {
                    override fun before(param: HookParam) {
                        val args = param.args ?: return
                        val settings = MessageBlockSettings(context.hostContext())
                        if (!settings.isEnabled()) return
                        val selfWxId = WeChatApis.account()?.selfWxId().orEmpty()
                        for (index in addMsgArgIndexes) {
                            val addMsg = args.getOrNull(index) ?: continue
                            val parsed = runCatching { parser.parseAddMsg(addMsg, selfWxId) }.getOrNull()
                                ?: continue
                            val decision = MessageBlockRules.decide(settings, parsed)
                            if (decision.blocked) {
                                if (KeywordNotificationRuntime.shouldAllowBlockedMessageIntoDatabase(context.hostContext(), parsed)) {
                                    HLog.d(
                                        "[Hchat:MessageBlock] 屏蔽放行: talker=" + parsed.talker +
                                            " type=" + parsed.type + " reason=keyword-notify"
                                    )
                                    return
                                }
                                HLog.d(
                                    "[Hchat:MessageBlock] 命中屏蔽: talker=" + parsed.talker +
                                        " type=" + parsed.type + " reason=" + decision.reason
                                )
                                postBlockedMessage(context, parsed)
                                param.result = null
                                return
                            }
                        }
                    }
                })
                count++
            }
        }
        installed = count > 0
        if (!installed) logError("AddMsg 屏蔽入口未找到", null)
        else HLog.d("[Hchat:MessageBlock] 屏蔽 Hook 安装: count=" + count)
        runCatching { MessageBlockCallGuard.install(context) }
            .onFailure { logError("通话拦截 Hook 安装异常", it) }
        return installed
    }

    private fun postBlockedMessage(context: FeatureContext, parsed: WeChatParsedMessage) {
        runCatching {
            context.eventBus().post(
                Events.MessageBlocked(
                    parsed.xml,
                    parsed.sender,
                    parsed.talker,
                    parsed.content,
                    parsed.type.toString(),
                    parsed.createTimeSeconds,
                    parsed.msgSvrId,
                    parsed.msgSource,
                    parsed.selfWxId,
                    parsed.nativeUrl
                )
            )
        }.onFailure {
            logError("屏蔽消息派发内部事件失败", it)
        }
    }

    private fun addMsgArgIndexes(method: Method, parser: h.Hchat.hooks.api.message.WeChatMessageParseApi): List<Int> {
        val types = method.parameterTypes ?: return emptyList()
        val result = ArrayList<Int>()
        for (i in types.indices) {
            if (parser.isLikelyAddMsgClass(types[i])) result += i
        }
        return result
    }

    companion object {
        const val ID = "message_block"
    }
}
