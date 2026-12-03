package h.Hchat.hooks.items.voicecountdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCountdownModelTest {
    @Test
    fun shortVoiceDurationsAreRecognized() {
        assertTrue(VoiceCountdownModel.looksLikeVoice(12_000, null))
        assertTrue(VoiceCountdownModel.looksLikeVoice(12_000, "/sdcard/voice2/abc.amr"))
        assertFalse(VoiceCountdownModel.looksLikeVoice(0, null))
        assertFalse(VoiceCountdownModel.looksLikeVoice(120_000, "music.mp3"))
        assertFalse(VoiceCountdownModel.looksLikeVoice(120_000, "/voice2/long.amr"))
    }

    @Test
    fun remainingMillisClampsToDuration() {
        assertEquals(12_000L, VoiceCountdownModel.remainingMillis(0, 12_000))
        assertEquals(7_500L, VoiceCountdownModel.remainingMillis(4_500, 12_000))
        assertEquals(0L, VoiceCountdownModel.remainingMillis(20_000, 12_000))
        assertEquals(12_000L, VoiceCountdownModel.remainingMillis(-5_000, 12_000))
        assertEquals(0L, VoiceCountdownModel.remainingMillis(1_000, 0))
    }

    @Test
    fun remainingTextRoundsUp() {
        assertEquals("剩余 12″", VoiceCountdownModel.formatRemaining(12_000))
        assertEquals("剩余 1″", VoiceCountdownModel.formatRemaining(1))
        assertEquals("剩余 1″", VoiceCountdownModel.formatRemaining(500))
        assertEquals("剩余 0″", VoiceCountdownModel.formatRemaining(0))
    }
}
