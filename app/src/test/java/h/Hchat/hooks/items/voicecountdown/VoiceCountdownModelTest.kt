package h.Hchat.hooks.items.voicecountdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun titleMatchesAllowsRemarkOnlyTitle() {
        assertTrue(VoiceCountdownModel.titleMatches("爸爸", "爸爸 (鸿源汽保)"))
        assertTrue(VoiceCountdownModel.titleMatches("最亲的人(5)", "最亲的人"))
        assertTrue(VoiceCountdownModel.titleMatches("RS(3)", "RS"))
        assertTrue(VoiceCountdownModel.titleMatches("爸爸 (鸿源汽保)", "爸爸"))
        assertTrue(VoiceCountdownModel.titleMatches("爸爸", "爸爸"))
        assertFalse(VoiceCountdownModel.titleMatches("2026-12-02 16:12:41", "爸爸 (鸿源汽保)"))
        assertFalse(VoiceCountdownModel.titleMatches("", "爸爸"))
        assertFalse(VoiceCountdownModel.titleMatches("爸爸", ""))
    }

    @Test
    fun bubbleTextFloorsSeconds() {
        assertEquals("22″", VoiceCountdownModel.formatBubbleRemaining(22_896))
        assertEquals("12″", VoiceCountdownModel.formatBubbleRemaining(12_000))
        assertEquals("1″", VoiceCountdownModel.formatBubbleRemaining(1_001))
        assertEquals("0″", VoiceCountdownModel.formatBubbleRemaining(0))
    }

    @Test
    fun amrDurationParsesFrames() {
        val header = "#!AMR\n".toByteArray(Charsets.US_ASCII)
        // 3 帧 mode 7（每帧 31 字节，含 1 字节帧头）
        val frame = ByteArray(31) { if (it == 0) 0x3C else 0x00 }
        val bytes = header + frame + frame + frame
        assertEquals(60, VoiceCountdownModel.amrDurationMillis(bytes))
    }

    @Test
    fun amrDurationRejectsNonAmr() {
        assertNull(VoiceCountdownModel.amrDurationMillis("not amr".toByteArray()))
        assertNull(VoiceCountdownModel.amrDurationMillis(ByteArray(0)))
        assertNull(VoiceCountdownModel.amrDurationMillis("#!AMR\n".toByteArray(Charsets.US_ASCII)))
    }

    @Test
    fun voiceDetectionAcceptsUppercaseAmr() {
        assertTrue(VoiceCountdownModel.looksLikeVoice(12_000, "/sdcard/voice2/ABC.AMR"))
    }

    @Test
    fun remainingTextRoundsPartialSecondUp() {
        assertEquals("剩余 2″", VoiceCountdownModel.formatRemaining(1_001))
        assertEquals("剩余 1″", VoiceCountdownModel.formatRemaining(1_000))
    }

    @Test
    fun estimatedDurationUsesAmrBitrate() {
        assertEquals(12_500, VoiceCountdownModel.estimatedAmrDurationMillis(20_000L))
        assertEquals(1_000, VoiceCountdownModel.estimatedAmrDurationMillis(100L))
        assertNull(VoiceCountdownModel.estimatedAmrDurationMillis(10L))
        assertNull(VoiceCountdownModel.estimatedAmrDurationMillis(500_000L))
    }
}
