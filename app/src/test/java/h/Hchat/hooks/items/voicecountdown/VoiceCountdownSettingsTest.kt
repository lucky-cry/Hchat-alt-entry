package h.Hchat.hooks.items.voicecountdown

import android.content.Context
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import h.Hchat.preferences.HchatStorage

/** 语音倒计时默认关闭，开关可持久化。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VoiceCountdownSettingsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = HchatStorage.preferences(context, VoiceCountdownSettings.PREFS_NAME)

    @Before
    fun setUp() {
        prefs.edit().clear().commit()
    }

    @After
    fun tearDown() {
        prefs.edit().clear().commit()
    }

    @Test
    fun disabledByDefault() {
        assertFalse(VoiceCountdownSettings.enabled(context))
    }

    @Test
    fun enableAndDisablePersist() {
        assertTrue(VoiceCountdownSettings.setEnabled(context, true))
        assertTrue(VoiceCountdownSettings.enabled(context))
        assertTrue(VoiceCountdownSettings.setEnabled(context, false))
        assertFalse(VoiceCountdownSettings.enabled(context))
    }
}
