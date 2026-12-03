package h.Hchat.media

import org.junit.Assert.assertEquals
import org.junit.Test

/** 音频错误码文案回归：排查日志里能直接读懂失败原因。 */
class AudioTransformBridgeErrorMessageTest {
    private val bridge = AudioTransformBridge()

    @Test
    fun knownCodesHaveReadableMessages() {
        assertEquals("成功", bridge.getErrorMessage(0))
        assertEquals("无法获取文件扩展名", bridge.getErrorMessage(-1))
        assertEquals("不支持的音频格式", bridge.getErrorMessage(-2))
        assertEquals("输出必须是 .silk 或 .slk", bridge.getErrorMessage(-10))
        assertEquals("MP3 解码错误", bridge.getErrorMessage(-301))
        assertEquals("AAC/M4A 解码错误 (格式不支持)", bridge.getErrorMessage(-803))
    }

    @Test
    fun rangeCodesAreCovered() {
        assertEquals("MP3 文件错误", bridge.getErrorMessage(-302))
        assertEquals("OGG 解码错误", bridge.getErrorMessage(-401))
        assertEquals("Silk 转 AAC/M4A 错误", bridge.getErrorMessage(-1001))
    }
}
