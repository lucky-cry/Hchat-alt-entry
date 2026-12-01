package h.Hchat.hooks.items.script

import bsh.Interpreter
import dalvik.system.DexClassLoader
import java.io.File

/** 插件 Java/Dex 脚本加载与代码执行。 */
internal object ScriptPluginLoader {
    fun evalCode(
        code: String,
        interpreter: Interpreter,
        lock: (Interpreter, () -> Any?) -> Any?
    ): Any? = lock(interpreter) { interpreter.eval(code) }

    fun loadJava(
        sourceFile: File,
        interpreter: Interpreter,
        lock: (Interpreter, () -> Unit) -> Unit
    ) {
        lock(interpreter) { interpreter.source(sourceFile.absolutePath) }
    }

    fun loadDex(
        sourceFile: File,
        pluginId: String,
        interpreter: Interpreter,
        parentClassLoader: ClassLoader,
        dexRoot: File,
        safeName: (String) -> String,
        digest: (File) -> String,
        lock: (Interpreter, () -> Unit) -> Unit
    ): ClassLoader {
        val pluginDexDir = File(dexRoot, safeName(pluginId)).apply { mkdirs() }
        val optimizedDir = File(pluginDexDir, "opt").apply { mkdirs() }
        val sourceDigest = digest(sourceFile).take(16)
        val copiedDex = File(
            pluginDexDir,
            "${sourceFile.nameWithoutExtension}_$sourceDigest.${sourceFile.extension.ifBlank { "dex" }}"
        )
        if (!copiedDex.isFile || copiedDex.length() != sourceFile.length()) {
            sourceFile.copyTo(copiedDex, overwrite = true)
        }
        copiedDex.setWritable(false, false)
        val classLoader = DexClassLoader(
            copiedDex.absolutePath,
            optimizedDir.absolutePath,
            null,
            parentClassLoader
        )
        lock(interpreter) { interpreter.addClassLoader(classLoader) }
        return classLoader
    }
}
