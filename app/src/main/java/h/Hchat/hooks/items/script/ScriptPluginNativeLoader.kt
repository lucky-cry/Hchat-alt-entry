package h.Hchat.hooks.items.script

import android.os.Build
import android.system.Os
import h.Hchat.utils.KavaReflector
import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.atomic.AtomicLong

/** 插件 SO 的校验、复制与 ClassLoader 绑定加载。 */
internal object ScriptPluginNativeLoader {
    private val nativeLoadLock = Any()
    private val loadedNativeLibraries = ArrayList<LoadedNativeLibrary>()
    private val nativeLoadSequence = AtomicLong(0L)

    fun load(
        pluginId: String,
        sourceFile: File,
        classLoader: ClassLoader,
        nativeRoot: File,
        safeName: (String) -> String,
        sha256: (File) -> String
    ) {
        require(android.os.Process.is64Bit()) { "当前版本仅支持 ARM64 微信进程" }
        validateNativeLibrary(sourceFile)
        val sourceDigest = sha256(sourceFile)
        val pluginNativeDir = File(nativeRoot, safeName(pluginId))
        require(pluginNativeDir.isDirectory || pluginNativeDir.mkdirs()) {
            "无法创建Native缓存目录: ${pluginNativeDir.absolutePath}"
        }
        synchronized(nativeLoadLock) {
            val sourceKey = sourceFile.absolutePath
            val loaded = loadedNativeLibraries.firstOrNull {
                it.sourcePath == sourceKey && it.classLoader === classLoader
            }
            loaded?.let {
                require(it.digest == sourceDigest) {
                    "SO内容已更新，但JNI ClassLoader未变化；请重新加载插件并传入新JNI类的ClassLoader，" +
                        "宿主ClassLoader无法热更新: ${sourceFile.absolutePath}"
                }
                return
            }

            // ART cannot safely unload a native library. A unique path makes an updated
            // library a new load while the previous mapping remains valid until process exit.
            val loadId = nativeLoadSequence.incrementAndGet().toString(36)
            val loaderId = Integer.toHexString(System.identityHashCode(classLoader))
            val copiedSo = File(
                pluginNativeDir,
                "${safeName(sourceFile.nameWithoutExtension)}_${sourceDigest}_${loaderId}_$loadId.so"
            )
            copyNativeLibrary(sourceFile, copiedSo, sourceDigest, sha256)
            Os.chmod(copiedSo.absolutePath, 0b100100100)
            require(!copiedSo.canWrite()) { "Native缓存无法设为只读: ${copiedSo.absolutePath}" }
            loadNativeLibrary(copiedSo, classLoader)
            loadedNativeLibraries += LoadedNativeLibrary(sourceKey, sourceDigest, classLoader)
        }
    }

    private fun validateNativeLibrary(file: File) {
        val header = ByteArray(20)
        val read = file.inputStream().use { it.read(header) }
        require(read == header.size &&
            header[0] == 0x7f.toByte() && header[1] == 'E'.code.toByte() &&
            header[2] == 'L'.code.toByte() && header[3] == 'F'.code.toByte()
        ) { "不是有效的ELF文件: ${file.name}" }
        require(header[4].toInt() == 2) {
            "仅支持64位ARM SO: ${file.name}"
        }
        val littleEndian = header[5].toInt() == 1
        require(littleEndian || header[5].toInt() == 2) { "SO字节序无效: ${file.name}" }
        val machine = if (littleEndian) {
            (header[18].toInt() and 0xff) or ((header[19].toInt() and 0xff) shl 8)
        } else {
            ((header[18].toInt() and 0xff) shl 8) or (header[19].toInt() and 0xff)
        }
        require(machine == 183) {
            "仅支持arm64-v8a SO: ${file.name}"
        }
    }

    private fun copyNativeLibrary(
        source: File,
        destination: File,
        expectedDigest: String,
        sha256: (File) -> String
    ) {
        val temp = File(
            destination.parentFile,
            ".${destination.name}.${android.os.Process.myPid()}.${Thread.currentThread().id}.tmp"
        )
        try {
            FileOutputStream(temp, false).use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
                output.fd.sync()
            }
            require(temp.length() == source.length()) { "Native缓存复制不完整: ${source.name}" }
            require(sha256(temp) == expectedDigest) { "Native缓存复制校验失败: ${source.name}" }
            try {
                Os.rename(temp.absolutePath, destination.absolutePath)
            } catch (error: Throwable) {
                if (destination.exists() && !destination.delete()) {
                    throw IllegalStateException("无法替换Native缓存: ${destination.absolutePath}", error)
                }
                if (!temp.renameTo(destination)) {
                    throw IllegalStateException("无法写入Native缓存: ${destination.absolutePath}", error)
                }
            }
        } finally {
            temp.delete()
        }
    }

    private fun loadNativeLibrary(file: File, classLoader: ClassLoader) {
        val runtimeClass = java.lang.Runtime::class.java
        val result = try {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    val method = KavaReflector.findDeclaredMethod(
                        runtimeClass,
                        "nativeLoad",
                        String::class.java,
                        ClassLoader::class.java,
                        Class::class.java
                    ) ?: throw NoSuchMethodException("Runtime.nativeLoad(String, ClassLoader, Class)")
                    KavaReflector.invokeOrThrow(method, null, file.absolutePath, classLoader, null)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                    val method = KavaReflector.findDeclaredMethod(
                        runtimeClass,
                        "nativeLoad",
                        String::class.java,
                        ClassLoader::class.java
                    ) ?: throw NoSuchMethodException("Runtime.nativeLoad(String, ClassLoader)")
                    KavaReflector.invokeOrThrow(method, null, file.absolutePath, classLoader)
                }
                else -> {
                    val method = KavaReflector.findDeclaredMethod(
                        runtimeClass,
                        "nativeLoad",
                        String::class.java,
                        ClassLoader::class.java,
                        String::class.java
                    ) ?: throw NoSuchMethodException("Runtime.nativeLoad(String, ClassLoader, String)")
                    KavaReflector.invokeOrThrow(
                        method,
                        null,
                        file.absolutePath,
                        classLoader,
                        file.parentFile?.absolutePath
                    )
                }
            }
        } catch (error: Throwable) {
            val cause = (error as? InvocationTargetException)?.targetException ?: error
            throw IllegalStateException("无法调用Android Native加载入口: ${cause.message}", cause)
        }
        val loadError = result as? String
        if (!loadError.isNullOrBlank()) {
            throw UnsatisfiedLinkError("SO加载失败(arm64-v8a): ${file.absolutePath}: $loadError")
        }
    }

    private data class LoadedNativeLibrary(
        val sourcePath: String,
        val digest: String,
        val classLoader: ClassLoader
    )
}
