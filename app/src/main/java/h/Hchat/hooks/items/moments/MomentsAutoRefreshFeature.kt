package h.Hchat.hooks.items.moments

import android.content.SharedPreferences
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.core.BaseFeature
import h.Hchat.hooks.core.DexInstallScheduler
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.preferences.HchatStorage
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

class MomentsAutoRefreshFeature : BaseFeature() {
    override fun featureId(): String = ID

    override fun name(): String = "朋友圈自动刷新"

    override fun onFeatureInit(context: FeatureContext) {
        registerSettingsProvider(MomentsAutoRefreshSettingsProvider())
    }

    override fun onFeatureInstall(context: FeatureContext) {
        DexInstallScheduler.schedule(
            "$ID:runtime",
            name(),
            DexInstallScheduler.Stage.WARMUP
        ) {
            startSharedRuntime(context, ::logError)
            true
        }
    }

    override fun onFeatureDestroy(context: FeatureContext) {
        stopSharedRuntime()
    }

    companion object {
        const val ID = "moments_auto_refresh"

        @Volatile
        private var sharedRuntime: MomentsAutoRefreshRuntime? = null

        /** 朋友圈通知/自动转发依赖此刷新；调用时确保内部开关已开启并启动运行时。 */
        fun ensureRunning(context: FeatureContext, logger: (String, Throwable?) -> Unit) {
            val prefs = HchatStorage.preferences(context.hostContext(), MomentsAutoRefreshSettings.PREFS_NAME)
            if (!prefs.getBoolean(MomentsAutoRefreshSettings.KEY_ENABLE, false)) {
                prefs.edit().putBoolean(MomentsAutoRefreshSettings.KEY_ENABLE, true).apply()
            }
            startSharedRuntime(context, logger)
        }

        private fun startSharedRuntime(context: FeatureContext, logger: (String, Throwable?) -> Unit) {
            synchronized(this) {
                if (sharedRuntime != null) return
                sharedRuntime = MomentsAutoRefreshRuntime(context, logger).also { it.start() }
            }
        }

        private fun stopSharedRuntime() {
            synchronized(this) {
                sharedRuntime?.destroy()
                sharedRuntime = null
            }
        }
    }
}

private class MomentsAutoRefreshRuntime(
    context: FeatureContext,
    private val logger: (String, Throwable?) -> Unit
) {
    private val prefs = HchatStorage.preferences(context.hostContext(), MomentsAutoRefreshSettings.PREFS_NAME)
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == MomentsAutoRefreshSettings.KEY_ENABLE ||
            key == MomentsAutoRefreshSettings.KEY_INTERVAL_SECONDS
        ) {
            reconfigure()
        }
    }
    @Volatile
    private var scheduler: ScheduledExecutorService? = null
    @Volatile
    private var generation = 0L

    fun start() {
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
        reconfigure()
    }

    fun destroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        stopScheduler()
    }

    @Synchronized
    private fun reconfigure() {
        stopSchedulerLocked()
        if (!prefs.getBoolean(MomentsAutoRefreshSettings.KEY_ENABLE, false)) return
        val current = ++generation
        // 按配置间隔调度，不再每秒唤醒一次；时间窗口/失败重试都通过下一次延迟表达。
        scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "Hchat-MomentsAutoRefresh").apply { isDaemon = true }
        }.also { it.schedule({ runOnce(current) }, 0L, TimeUnit.MILLISECONDS) }
    }

    @Synchronized
    private fun stopScheduler() {
        stopSchedulerLocked()
    }

    private fun stopSchedulerLocked() {
        generation++
        scheduler?.shutdownNow()
        scheduler = null
    }

    private fun intervalMillis(): Long = prefs.getInt(
        MomentsAutoRefreshSettings.KEY_INTERVAL_SECONDS,
        MomentsAutoRefreshSettings.DEFAULT_INTERVAL_SECONDS
    ).coerceAtLeast(MIN_INTERVAL_SECONDS).toLong() * 1000L

    private fun runOnce(expectedGeneration: Long) {
        val executor = scheduler ?: return
        if (expectedGeneration != generation) return
        if (!prefs.getBoolean(MomentsAutoRefreshSettings.KEY_ENABLE, false)) return
        val interval = intervalMillis()
        val nextDelay = if (prefs.getBoolean(MomentsAutoRefreshSettings.KEY_TIME_WINDOW_ENABLE, false) &&
            !isInMomentsTimeWindow(
                prefs.getString(MomentsAutoRefreshSettings.KEY_START_TIME, MomentsAutoRefreshSettings.DEFAULT_START_TIME).orEmpty(),
                prefs.getString(MomentsAutoRefreshSettings.KEY_END_TIME, MomentsAutoRefreshSettings.DEFAULT_END_TIME).orEmpty()
            )
        ) {
            minOf(interval, WINDOW_RECHECK_MS)
        } else {
            val now = System.currentTimeMillis()
            val refreshed = runCatching { WeChatApis.snsApi()?.refreshTimeline() == true }
                .onSuccess { saveResult(now, if (it) "刷新请求已提交" else "刷新请求提交失败") }
                .onFailure {
                    saveResult(now, "刷新异常：${it.message.orEmpty()}")
                    logger("朋友圈自动刷新失败", it)
                }
                .getOrDefault(false)
            if (refreshed) interval else minOf(interval, RETRY_DELAY_MS)
        }
        runCatching { executor.schedule({ runOnce(expectedGeneration) }, nextDelay, TimeUnit.MILLISECONDS) }
    }

    private fun saveResult(time: Long, result: String) {
        prefs.edit()
            .putLong(MomentsAutoRefreshSettings.KEY_LAST_TIME, time)
            .putString(MomentsAutoRefreshSettings.KEY_LAST_RESULT, result)
            .apply()
    }

    companion object {
        private const val RETRY_DELAY_MS = 30_000L
        private const val MIN_INTERVAL_SECONDS = 1
        private const val WINDOW_RECHECK_MS = 60_000L
    }
}
