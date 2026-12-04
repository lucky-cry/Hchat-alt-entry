package h.Hchat.ui.miuix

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

/** 首次使用帮助只弹一次。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HelpGateTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        h.Hchat.preferences.HchatStorage.preferences(context, HELP_GATE_PREFS).edit().clear().commit()
    }

    @After
    fun tearDown() {
        h.Hchat.preferences.HchatStorage.preferences(context, HELP_GATE_PREFS).edit().clear().commit()
    }

    @Test
    fun firstUseHelpShowsOnlyOnce() {
        assertTrue(HelpGate.shouldShowFirstUse(context))
        HelpGate.markShown(context)
        assertFalse(HelpGate.shouldShowFirstUse(context))
    }
}
