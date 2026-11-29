package h.Hchat.ui.miuix

import h.Hchat.ui.FeatureSettingsProvider
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsProviderAuditTest {
    private class FakeProvider(private val id: String) : FeatureSettingsProvider {
        override fun featureId(): String = id
        override fun title(): String = id
        override fun subtitle(): String = ""
    }

    @Test
    fun reportsOnlyProvidersMissingFromGroupsAndHiddenList() {
        val visible = FakeProvider("visible")
        val hidden = FakeProvider("hidden")
        val missing = FakeProvider("missing")
        val groups = listOf(FeatureGroupEntry("聊天", listOf(visible)))

        assertEquals(
            listOf("missing"),
            ungroupedSettingProviderIds(
                providers = listOf(visible, hidden, missing),
                groups = groups,
                hiddenIds = setOf("hidden")
            )
        )
    }
}
