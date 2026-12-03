package h.Hchat.hooks.items.inputhint

import org.junit.Assert.assertEquals
import org.junit.Test

/** 输入框提示模板回归：占位符替换、空模板回退与日期 key。 */
class InputHintSettingsTest {
    private val stats = InputHintStats(
        totalMessages = 12,
        textMessages = 8,
        textCharacters = 345,
        emojiMessages = 2,
        transferMessages = 1,
        redPacketMessages = 1,
        fileMessages = 0
    )

    @Test
    fun rendersAllPlaceholders() {
        val template = "总\${totalMsg} 文\${textMsg} 字\${textWord} 表情\${emojiMsg} " +
            "转账\${transferMsg} 红包\${redBagMsg} 文件\${fileMsg}"
        assertEquals("总12 文8 字345 表情2 转账1 红包1 文件0", InputHintSettings.renderTemplate(template, stats))
    }

    @Test
    fun replacesRepeatedPlaceholder() {
        assertEquals("12-12-12", InputHintSettings.renderTemplate("\${totalMsg}-\${totalMsg}-\${totalMsg}", stats))
    }

    @Test
    fun unknownPlaceholdersStayUntouched() {
        assertEquals("未知\${unknown} 12", InputHintSettings.renderTemplate("未知\${unknown} \${totalMsg}", stats))
    }

    @Test
    fun blankTemplateFallsBackToDefault() {
        val expected = InputHintSettings.DEFAULT_TEMPLATE.replace("\${totalMsg}", "12")
        assertEquals(expected, InputHintSettings.renderTemplate("", stats))
        assertEquals(expected, InputHintSettings.renderTemplate("   ", stats))
        assertEquals(InputHintSettings.DEFAULT_TEMPLATE, InputHintSettings.normalizeTemplate(null))
    }

    @Test
    fun dayKeyUsesLocalDate() {
        val millis = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.JANUARY, 2, 15, 30, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        assertEquals("2026-01-02", InputHintSettings.dayKey(millis))
    }
}
