package h.Hchat.hooks.core

import h.Hchat.event.Events
import h.Hchat.hooks.items.settings.SettingsFeature
import h.Hchat.hooks.items.conversationgroup.ConversationGroupHomeProjection
import h.Hchat.preferences.TermsGate
import h.Hchat.utils.HLog
import java.util.Collections

/**
 * 功能模块调度器。
 *
 * 日志约定（排查入口，grep [Hchat:FeatureManager] 即可看到全量安装过程）：
 * - install.start / install.skip / install.ok / install.error / install.done
 * - config.changed  设置项变更分发
 * - destroy.ok / destroy.done
 */
class FeatureManager {
    private val features = ArrayList<Feature>()
    private val installedFeatures = ArrayList<Feature>()

    fun register(feature: Feature?): FeatureManager {
        if (feature != null) {
            features.add(feature)
        }
        return this
    }

    fun features(): List<Feature> = Collections.unmodifiableList(features)

    fun installedFeatures(): List<Feature> = Collections.unmodifiableList(installedFeatures)

    fun installAll(context: FeatureContext) {
        val termsAccepted = TermsGate.isAccepted(context.configStore())
        // 一次性清理旧版「极简默认值」迁移写入的全局 <id>_enabled 键，避免回退后功能仍被跳过。
        runCatching {
            val globalPrefs = context.configStore().getGlobalPrefs()
            val stale = globalPrefs.all.keys.filter { it.endsWith("_enabled") }
            if (stale.isNotEmpty()) {
                val editor = globalPrefs.edit()
                stale.forEach { editor.remove(it) }
                editor.apply()
                HLog.i("$TAG 清理旧全局开关键: count=" + stale.size)
            }
        }.onFailure { HLog.e("$TAG 清理旧全局开关键失败", it) }
        HLog.e("$TAG install.start: features=${features.size} termsAccepted=$termsAccepted")
        val initializedFeatures = ArrayList<Feature>()
        for (feature in features) {
            val displayName = safeName(feature)
            val featureId = safeId(feature)
            if (!termsAccepted && feature.featureId() != SettingsFeature.ID) {
                continue
            }
            try {
                feature.onInit(context)
                initializedFeatures.add(feature)
            } catch (e: Throwable) {
                HLog.e("$TAG install.error: phase=init id=$featureId name=$displayName", e)
            }
        }

        for (feature in initializedFeatures) {
            val displayName = safeName(feature)
            val featureId = safeId(feature)
            try {
                if (!feature.isEnabled(context)) {
                    HLog.e("$TAG install.skip: id=$featureId name=$displayName reason=disabled")
                    continue
                }
            } catch (e: Throwable) {
                HLog.e("$TAG install.warn: id=$featureId name=$displayName reason=isEnabled-error fallback=install", e)
            }

            try {
                feature.install(context)
                installedFeatures.add(feature)
                HLog.e("$TAG install.ok: id=$featureId name=$displayName")
                try {
                    context.eventBus().post(Events.FeatureInstalled(displayName))
                } catch (_: Throwable) {
                }
            } catch (e: Throwable) {
                HLog.e("$TAG install.error: phase=install id=$featureId name=$displayName", e)
            }
        }
        HLog.e("$TAG install.done: installed=${installedFeatures.size}/${features.size}")
        DexInstallScheduler.markDexBridgeReady()
    }

    fun notifyConfigChanged(context: FeatureContext, featureId: String?, key: String?) {
        for (feature in installedFeatures) {
            if (featureId != null && featureId != feature.featureId()) continue
            try {
                HLog.e("$TAG config.changed: id=${safeId(feature)} key=${key ?: "*"}")
                feature.onConfigChanged(context, key)
            } catch (e: Throwable) {
                HLog.e("$TAG onConfigChanged 异常: ${safeName(feature)}, error=$e", e)
            }
        }
    }

    fun destroyAll(context: FeatureContext) {
        HLog.e("$TAG destroy.start: installed=${installedFeatures.size}")
        DexInstallScheduler.cancelAll()
        // 先使旧安装租约失效，不等待后台定位，也不允许销毁后重新挂钩。
        HookRegistry.get().unhookAll()
        for (i in installedFeatures.size - 1 downTo 0) {
            val feature = installedFeatures[i]
            try {
                feature.onDestroy(context)
                HLog.e("$TAG destroy.ok: id=${safeId(feature)}")
            } catch (e: Throwable) {
                HLog.e("$TAG destroy.error: id=${safeId(feature)} name=${safeName(feature)}", e)
            }
        }
        installedFeatures.clear()
        HLog.e("$TAG destroy.done")
        // 首页投影由聊天分组与标签栏共享，只在全量卸载后复位。
        ConversationGroupHomeProjection.resetAfterUnhookAll()
    }

    private fun safeId(feature: Feature): String {
        return try {
            feature.featureId().ifEmpty { feature.javaClass.name }
        } catch (_: Throwable) {
            feature.javaClass.name
        }
    }

    private fun safeName(feature: Feature): String {
        return try {
            val name = feature.name()
            if (name.isEmpty()) feature.javaClass.name else name
        } catch (_: Throwable) {
            feature.javaClass.name
        }
    }

    companion object {
        private const val TAG = "[Hchat:FeatureManager]"
    }
}
