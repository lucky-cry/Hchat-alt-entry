package h.Hchat.hooks.items.script

import android.content.Context
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.preferences.HchatStorage

/** 脚本插件运行时基础能力查询。 */
internal object ScriptPluginRuntimeSupport {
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
