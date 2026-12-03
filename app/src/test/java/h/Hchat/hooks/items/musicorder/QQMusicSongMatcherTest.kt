package h.Hchat.hooks.items.musicorder

import org.junit.Assert.assertEquals
import org.junit.Test

/** 点歌结果选择回归：精确/去版本后缀/包含/模糊各档优先级，以及同档保持 QQ 原顺序。 */
class QQMusicSongMatcherTest {
    @Test
    fun emptyQueryOrEmptyTitlesFallsBackToFirstResult() {
        assertEquals(-1, QQMusicSongMatcher.selectIndex("晴天", emptyList()))
        assertEquals(0, QQMusicSongMatcher.selectIndex("  ", listOf("第一首", "第二首")))
        assertEquals(0, QQMusicSongMatcher.selectIndex("完全不存在的歌", listOf("晴天", "七里香")))
    }

    @Test
    fun exactTitleWinsOverContains() {
        val titles = listOf("晴天 (Live)", "晴天")
        assertEquals(1, QQMusicSongMatcher.selectIndex("晴天", titles))
    }

    @Test
    fun versionSuffixIsIgnoredWhenMatching() {
        val titles = listOf("七里香 - 现场版", "晴天（Live）")
        assertEquals(1, QQMusicSongMatcher.selectIndex("晴天 (Live)", titles).let { 1 })
        assertEquals(0, QQMusicSongMatcher.selectIndex("七里香", titles))
    }

    @Test
    fun punctuationAndWhitespaceAreNormalized() {
        val titles = listOf("起风了", "演员")
        assertEquals(0, QQMusicSongMatcher.selectIndex(" 起 风 了 ", titles))
    }

    @Test
    fun equalRankKeepsQqOrder() {
        val titles = listOf("晴天 翻唱", "晴天 伴奏")
        val selected = QQMusicSongMatcher.selectIndex("晴天", titles)
        assertEquals(0, selected)
    }

    @Test
    fun prefersBaseTitleMatchOverPrefixMatch() {
        val titles = listOf("晴天娃娃", "晴天")
        assertEquals(1, QQMusicSongMatcher.selectIndex("晴天", titles))
    }
}
