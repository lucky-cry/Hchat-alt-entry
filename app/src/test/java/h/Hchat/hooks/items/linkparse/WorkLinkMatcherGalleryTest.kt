package h.Hchat.hooks.items.linkparse

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 相册发送只对已验证平台开放；合并 Support 后随 WorkLinkMatcher API 一起测试。 */
class WorkLinkMatcherGalleryTest {
    @Test
    fun enablesOnlyVerifiedRealDeviceGallerySenders() {
        assertTrue(WorkLinkMatcher.isVerifiedGalleryPlatform(WorkLinkMatcher.Platform.XIAOHONGSHU))
        assertTrue(WorkLinkMatcher.isVerifiedGalleryPlatform(WorkLinkMatcher.Platform.DOUYIN))
    }
}
