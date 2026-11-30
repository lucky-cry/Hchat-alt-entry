package h.Hchat.hooks.items.script

import java.io.File
import java.util.Properties

/** 脚本插件目录元数据解析。 */
internal object ScriptPluginMetadata {
    private const val TAG = "[Hchat:Script]"
    private val AGENT_TRANSACTION_DIRECTORY = Regex(
        "^\\..+\\.agent-(?:new|old|copy)-[A-Za-z0-9]+$"
    )

    fun readMeta(pluginDir: File): Properties {
        val properties = Properties()
        val info = File(pluginDir, "info.prop")
        if (!info.isFile) return properties
        runCatching {
            info.reader(Charsets.UTF_8).use { properties.load(it) }
        }.onFailure {
            h.Hchat.utils.HLog.e("$TAG 读取插件信息失败: ${pluginDir.name} ${it.message}", it)
        }
        return properties
    }

    fun isPluginDirectory(file: File): Boolean {
        return file.isDirectory && !AGENT_TRANSACTION_DIRECTORY.matches(file.name)
    }
}
