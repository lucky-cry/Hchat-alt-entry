package h.Hchat.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 点歌语音截取的核心文件操作：只复制前 N 字节，异常输入一律失败。 */
class AudioPcmTrimmerTest {
    private fun tempFile(bytes: ByteArray): File {
        val dir = Files.createTempDirectory("audio-trimmer").toFile()
        return File(dir, "pcm.bin").apply { writeBytes(bytes) }
    }

    @Test
    fun copiesOnlyPrefixWhenLimitIsSmaller() {
        val input = tempFile(ByteArray(1000) { (it % 256).toByte() })
        val output = File(input.parentFile, "trimmed.bin")
        assertTrue(AudioPcmTrimmer.copyPrefix(input, output, 400L))
        assertEquals(400, output.length().toInt())
        assertArrayEquals(input.readBytes().copyOf(400), output.readBytes())
    }

    @Test
    fun copiesWholeFileWhenLimitIsLarger() {
        val input = tempFile(ByteArray(100))
        val output = File(input.parentFile, "trimmed.bin")
        assertTrue(AudioPcmTrimmer.copyPrefix(input, output, 10_000L))
        assertEquals(100, output.length().toInt())
    }

    @Test
    fun invalidLimitFails() {
        val input = tempFile(ByteArray(100))
        val output = File(input.parentFile, "trimmed.bin")
        assertFalse(AudioPcmTrimmer.copyPrefix(input, output, 0L))
        assertFalse(AudioPcmTrimmer.copyPrefix(input, output, -1L))
    }

    @Test
    fun missingInputFails() {
        val dir = Files.createTempDirectory("audio-trimmer").toFile()
        val output = File(dir, "trimmed.bin")
        assertFalse(AudioPcmTrimmer.copyPrefix(File(dir, "missing.pcm"), output, 100L))
    }
}
