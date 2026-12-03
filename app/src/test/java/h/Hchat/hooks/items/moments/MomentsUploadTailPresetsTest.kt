package h.Hchat.hooks.items.moments

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 朋友圈上传尾巴预设回归：选项去重、按 appId+名称匹配、选择落盘。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MomentsUploadTailPresetsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun optionsAreUniqueByNameAndNonBlank() {
        val options = MomentsUploadTailPresets.options
        assertTrue(options.isNotEmpty())
        assertTrue(options.all { it.name.isNotBlank() })
        assertEquals(options.size, options.map { it.name }.distinct().size)
        assertTrue(options.size <= MomentsUploadTailPresets.sourceEntries.size)
    }

    @Test
    fun matchingPresetRequiresExactAppIdAndName() {
        val preset = MomentsUploadTailPresets.options.first()
        assertSame(preset, MomentsUploadTailPresets.matchingPreset(preset.appId, preset.name))
        assertNull(MomentsUploadTailPresets.matchingPreset(preset.appId, preset.name + "x"))
        assertNull(MomentsUploadTailPresets.matchingPreset("wx_not_exists", preset.name))
        assertNull(MomentsUploadTailPresets.matchingPreset("", ""))
    }

    @Test
    fun saveSelectionWritesSdkIdAndName() {
        val prefs = context.getSharedPreferences("moments_upload_tail_test", Context.MODE_PRIVATE)
        val preset = MomentsUploadTailPresets.options.first()
        MomentsUploadTailPresets.saveSelection(prefs, preset)
        assertEquals(preset.appId, prefs.getString(MomentsUploadTailSettings.KEY_SDK_ID, null))
        assertEquals(preset.name, prefs.getString(MomentsUploadTailSettings.KEY_SDK_APP_NAME, null))
        assertFalse(preset.name.isBlank())
    }
}
