package h.Hchat.hooks.items.script

import bsh.Interpreter
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/** 插件脚本快照的编译、读取和密钥。 */
internal object ScriptPluginSnapshot {
    const val SNAPSHOT_SUFFIX = ".bshs"

    fun compile(
        sourceFile: File,
        pluginId: String,
        interpreter: Interpreter,
        lock: (Interpreter, () -> Any?) -> Any?
    ): String {
        val outputFile = File(sourceFile.absolutePath + SNAPSHOT_SUFFIX)
        lock(interpreter) {
            interpreter.compileSnapshot(
                sourceFile.absolutePath,
                outputFile.absolutePath,
                key(pluginId)
            )
        }
        return outputFile.absolutePath
    }

    fun evalFile(
        snapshotFile: File,
        pluginId: String,
        interpreter: Interpreter,
        lock: (Interpreter, () -> Any?) -> Any?
    ): Any? {
        return lock(interpreter) {
            interpreter.evalSnapshot(snapshotFile.absolutePath, key(pluginId))
        }
    }

    fun evalStream(
        pluginId: String,
        interpreter: Interpreter,
        inputStream: InputStream,
        lock: (Interpreter, () -> Any?) -> Any?
    ): Any? {
        return lock(interpreter) {
            interpreter.evalSnapshot(inputStream, key(pluginId))
        }
    }

    fun evalBytes(
        pluginId: String,
        interpreter: Interpreter,
        data: ByteArray,
        lock: (Interpreter, () -> Any?) -> Any?
    ): Any? = evalStream(pluginId, interpreter, ByteArrayInputStream(data), lock)

    fun key(pluginId: String): SecretKey = SecretKeySpec(keyBytes(), "AES")

    private fun keyBytes(): ByteArray {
        val mask = 0x5a
        val data = byteArrayOf(
            0x6a, 0x6b, 0x68, 0x69,
            0x6e, 0x6f, 0x6c, 0x6d,
            0x62, 0x63, 0x3b, 0x38,
            0x39, 0x3e, 0x3f, 0x3c
        )
        return ByteArray(data.size) { index -> (data[index].toInt() xor mask).toByte() }
    }
}
