package h.Hchat.hooks.items.script

import android.os.FileObserver
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** 脚本插件目录监听器，主文件变更时触发防抖重载。 */
internal object ScriptPluginObservers {
    private var rootObserver: FileObserver? = null
    private val dirObservers = ConcurrentHashMap<String, FileObserver>()

    fun removeDir(pluginId: String) {
        dirObservers.remove(pluginId)?.stopWatching()
    }

@Synchronized
fun start(
        root: File,
        notifyChanged: () -> Unit,
        scheduleReload: (String) -> Unit,
        cancelReload: (String) -> Unit
    ) {
        if (rootObserver == null) {
        rootObserver = object : FileObserver(
            root.absolutePath,
            CREATE or DELETE or MOVED_TO or MOVED_FROM or DELETE_SELF or MOVE_SELF
        ) {
            override fun onEvent(event: Int, path: String?) {
                refresh(root, notifyChanged, scheduleReload, cancelReload)
                notifyChanged()
            }
        }.also { it.startWatching() }
    }
    refresh(root, notifyChanged, scheduleReload, cancelReload)
}

@Synchronized
private fun refresh(root: File, notifyChanged: () -> Unit, scheduleReload: (String) -> Unit, cancelReload: (String) -> Unit) {
    val currentIds = root.listFiles()
        ?.asSequence()
        ?.filter(ScriptPluginCatalog::isPluginDirectory)
        ?.map { it.name }
        ?.toSet()
        ?: emptySet()
    val stale = dirObservers.keys.filter { it !in currentIds }
    for (pluginId in stale) {
        ScriptPluginObservers.removeDir(pluginId)
        cancelReload(pluginId)
    }
    root.listFiles()
        ?.filter(ScriptPluginCatalog::isPluginDirectory)
        ?.forEach { dir ->
            if (dirObservers.containsKey(dir.name)) return@forEach
            val observer = object : FileObserver(
                dir.absolutePath,
                CLOSE_WRITE or CREATE or DELETE or MOVED_TO or MOVED_FROM or DELETE_SELF or MOVE_SELF
            ) {
                override fun onEvent(event: Int, path: String?) {
                    val fileName = path?.substringAfterLast('/') ?: ""
                    if (fileName.isEmpty()) {
                        notifyChanged()
                        return
                    }
                    if (fileName == ScriptPluginRuntime.MAIN_FILE) {
                        notifyChanged()
                        scheduleReload(dir.name)
                        return
                    }
                    if (fileName == ScriptPluginRuntime.INFO_FILE || fileName == ScriptPluginRuntime.README_FILE) {
                        notifyChanged()
                    }
                }
            }
            observer.startWatching()
            dirObservers[dir.name] = observer
        }
}
    fun reloadFromFileChange(
        context: android.content.Context,
        pluginId: String,
        reload: (android.content.Context, String) -> Result<Unit>,
        displayName: (String) -> String?,
        notifyChanged: () -> Unit
    ) {
        Thread({
            val result = reload(context, pluginId)
            if (result.isFailure) {
                val name = displayName(pluginId)
                h.Hchat.preferences.HchatStorage.preferences(context, ScriptPluginSettings.PREFS_NAME)
                    .edit()
                    .putBoolean(ScriptPluginSettings.pluginEnableKey(pluginId), false)
                    .apply()
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(
                        context,
                        "加载[${name ?: "未知"}]失败，已自动关闭",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
            notifyChanged()
        }, "Hchat-Script-AutoReload-$pluginId").start()
    }
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val reloadTasks = java.util.concurrent.ConcurrentHashMap<String, Runnable>()

    fun scheduleReload(pluginId: String, delayMs: Long, block: () -> Unit) {
        val task = Runnable {
            reloadTasks.remove(pluginId)
            block()
        }
        reloadTasks.put(pluginId, task)?.let { handler.removeCallbacks(it) }
        handler.postDelayed(task, delayMs)
    }

    fun cancelReload(pluginId: String) {
        reloadTasks.remove(pluginId)?.let { handler.removeCallbacks(it) }
    }
}
