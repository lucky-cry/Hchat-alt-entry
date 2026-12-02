package h.Hchat.hooks.items.script

import android.content.Context
import android.os.SystemClock
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.preferences.HchatStorage

/** 脚本插件运行时基础能力查询。 */
internal object ScriptPluginRuntimeSupport {
    fun awaitScriptApiReady(context: Context): Boolean {
        val deadline = SystemClock.elapsedRealtime() + 30_000L
        var pollDelay = 250L
        while (SystemClock.elapsedRealtime() < deadline) {
            if (!isPluginRuntimeEnabled(context)) return false
            if (isScriptApiReady()) return true
            SystemClock.sleep(pollDelay)
            pollDelay = (pollDelay * 2L).coerceAtMost(2_000L)
        }
        return false
    }

    fun hasEnabledAppBrand(
        context: Context,
        process: String,
        plugins: (Context) -> List<ScriptPluginRuntime.ScriptPlugin>,
        isEnabled: (Context, String) -> Boolean
    ): Boolean {
        return plugins(context).any { plugin -> process in plugin.processScope && isEnabled(context, plugin.id) }
    }

    fun isScriptApiReady(): Boolean {
        val rows = WeChatApis.database()?.query(
            "SELECT name FROM sqlite_master " +
                "WHERE type='table' AND name IN ('rcontact','chatroom')",
            null
        ).orEmpty()
        val tables = rows.mapNotNull { it["name"]?.toString() }.toSet()
        return tables.contains("rcontact") && tables.contains("chatroom")
    }

    fun isPluginRuntimeEnabled(context: Context): Boolean {
        return HchatStorage.preferences(context, ScriptPluginSettings.PREFS_NAME)
            .getBoolean(ScriptPluginSettings.KEY_ENABLE, ScriptPluginSettings.DEFAULT_ENABLE)
    }

    fun supportsProcess(plugin: ScriptPluginRuntime.ScriptPlugin, process: String): Boolean {
        return process in plugin.processScope
    }
}
