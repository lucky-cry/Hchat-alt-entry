package h.Hchat.hooks.items.script

import java.io.File
import java.util.Locale
import java.util.Properties

internal object ScriptPluginCatalog {
    const val MAIN_FILE = "main.java"
    private const val PROCESS_MAIN = "main"
    private const val PROCESS_APPBRAND = "appbrand"
    private val invalidProcessWarnings = java.util.Collections.synchronizedSet(HashSet<String>())

    fun list(root: File): List<ScriptPluginRuntime.ScriptPlugin> {
        if (!root.isDirectory) return emptyList()
        return root.listFiles()
            ?.asSequence()
            ?.filter(::isPluginDirectory)
            ?.mapNotNull { dir ->
                val mainFile = File(dir, MAIN_FILE)
                if (!mainFile.isFile) return@mapNotNull null
                val meta = readPluginMeta(dir)
                ScriptPluginRuntime.ScriptPlugin(
                    id = dir.name,
                    name = meta.getProperty("name")?.takeIf { it.isNotBlank() } ?: dir.name,
                    dir = dir,
                    mainFile = mainFile,
                    author = meta.getProperty("author").orEmpty(),
                    version = meta.getProperty("version").orEmpty(),
                    updateTime = meta.getProperty("updateTime").orEmpty(),
                    displayName = meta.getProperty("name")?.takeIf { it.isNotBlank() },
                    processScope = parseProcessScope(dir.name, meta.getProperty("process"))
                )
            }
            ?.sortedBy { it.id.lowercase(Locale.US) }
            ?.toList()
            ?: emptyList()
    }

    fun isPluginDirectory(file: File): Boolean =
        ScriptPluginMetadata.isPluginDirectory(file)

    fun readPluginMeta(pluginDir: File): Properties =
        ScriptPluginMetadata.readMeta(pluginDir)

    fun parseProcessScope(pluginId: String, rawValue: String?): Set<String> {
        if (rawValue.isNullOrBlank()) return setOf(PROCESS_MAIN)
        val result = LinkedHashSet<String>()
        val values = rawValue.lowercase(Locale.US)
            .split(Regex("[,;|\\s]+"))
            .filter { it.isNotBlank() }
        val invalid = values.filterNot {
            it == PROCESS_MAIN || it == PROCESS_APPBRAND || it == "all"
        }
        if (invalid.isNotEmpty()) {
            val warningKey = "$pluginId:${rawValue.trim()}"
            if (invalidProcessWarnings.add(warningKey)) {
                h.Hchat.utils.HLog.e(
                    "$TAG 插件进程配置无效，已拒绝加载: plugin=$pluginId process=${rawValue.trim()}"
                )
            }
            return emptySet()
        }
        values.forEach { value ->
            when (value) {
                PROCESS_MAIN -> result += PROCESS_MAIN
                PROCESS_APPBRAND -> result += PROCESS_APPBRAND
                "all" -> {
                    result += PROCESS_MAIN
                    result += PROCESS_APPBRAND
                }
            }
        }
        if (result.isEmpty()) return setOf(PROCESS_MAIN)
        return result
    }

    private const val TAG = "[Hchat:ScriptPlugin]"
}
