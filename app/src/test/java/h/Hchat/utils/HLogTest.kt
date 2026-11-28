package h.Hchat.utils

import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HLogTest {
    private var logDir: File? = null

    @After
    fun tearDown() {
        HLog.setEnabled(false)
        HLog.clearLogs()
        HLog.clearOverride()
        logDir?.deleteRecursively()
    }

    @Test
    fun asyncWriterPersistsLevelsPidAndThrowable() {
        val dir = Files.createTempDirectory("hchat-log-test").toFile()
        logDir = dir
        HLog.setEnabled(true)
        HLog.installSink { _, _ -> }
        HLog.setLogDirectory(dir)

        HLog.i("async-info")
        HLog.d("async-debug")
        HLog.e("async-error", IllegalStateException("boom-marker"))
        HLog.flushLogFile()

        val text = File(dir, "current.log").readText()
        assertTrue(text.contains("[I]"))
        assertTrue(text.contains("[D]"))
        assertTrue(text.contains("[E]"))
        assertTrue(text.contains("async-info"))
        assertTrue(text.contains("async-debug"))
        assertTrue(text.contains("async-error"))
        assertTrue(text.contains("boom-marker"))
        assertTrue(Regex("""\[\d+]""").containsMatchIn(text))
    }

    @Test
    fun clearLogsRemovesMemoryAndCurrentFile() {
        val dir = Files.createTempDirectory("hchat-log-clear").toFile()
        logDir = dir
        HLog.setEnabled(true)
        HLog.installSink { _, _ -> }
        HLog.setLogDirectory(dir)
        HLog.i("will-be-cleared")
        HLog.flushLogFile()
        HLog.clearLogs()

        assertTrue(HLog.bufferedCount() == 0)
        assertTrue(!File(dir, "current.log").exists() || File(dir, "current.log").length() == 0L)
    }
}
