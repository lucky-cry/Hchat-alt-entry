package h.Hchat.ui.miuix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleVersionCompareTest {
    @Test
    fun semverComparisonIgnoresVersionCode() {
        assertTrue(compareModuleVersions("6.7.1", 0, "6.7.0", 1032) > 0)
        assertFalse(compareModuleVersions("6.7.0", 9999999, "6.7.1", 0) > 0)
        assertEquals(0, compareModuleVersions("6.7.1", 0, "6.7.1", 1033))
    }

    @Test
    fun fallsBackToVersionCodeWhenNameIsNotSemver() {
        assertTrue(compareModuleVersions("test build", 1200, "6.7.0", 1032) > 0)
        assertFalse(compareModuleVersions("test build", 1000, "6.7.0", 1032) > 0)
    }

    @Test
    fun syntheticCodeForGithubVersions() {
        assertEquals(6_007_001, moduleVersionCodeFromName("6.7.1"))
        assertEquals("（1032）", moduleVersionCodeSuffix(1032))
        assertEquals("", moduleVersionCodeSuffix(6_007_001))
    }
}
