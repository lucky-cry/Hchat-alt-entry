package h.Hchat.media

import java.io.File

/** PCM 按字节截取的纯文件操作，便于 Gradle 单测覆盖（微信语音 ≤60 秒的截取逻辑）。 */
object AudioPcmTrimmer {
    private const val BUFFER_SIZE = 64 * 1024

    /**
     * 把 [input] 的前 [limitBytes] 字节复制到 [output]。
     * 返回 false 表示输入不存在、上限非法或读写失败（调用方据此放弃语音，而不是把超长音频交给微信）。
     */
    fun copyPrefix(input: File, output: File, limitBytes: Long): Boolean {
        if (!input.isFile || limitBytes <= 0L) return false
        return runCatching {
            var remaining = limitBytes
            input.inputStream().use { source ->
                output.outputStream().use { target ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (remaining > 0L) {
                        val read = source.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (read <= 0) break
                        target.write(buffer, 0, read)
                        remaining -= read
                    }
                }
            }
            true
        }.getOrDefault(false)
    }
}
