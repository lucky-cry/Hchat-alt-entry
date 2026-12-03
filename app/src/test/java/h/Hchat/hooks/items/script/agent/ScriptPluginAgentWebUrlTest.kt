package h.Hchat.hooks.items.script.agent

import java.net.InetAddress
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Web 搜索 URL 解析与内网防护回归（SSRF 相关判定）。 */
class ScriptPluginAgentWebUrlTest {
    private fun host(url: String) = url.toHttpUrl()

    @Test
    fun extractUrlTrimsTrailingPunctuation() {
        assertEquals(
            "https://example.com/a?b=1",
            ScriptPluginAgentWebSearch.extractUrl("请看 https://example.com/a?b=1.")
        )
        assertNull(ScriptPluginAgentWebSearch.extractUrl("没有链接"))
        assertNull(ScriptPluginAgentWebSearch.extractUrl("ftp://example.com/file"))
    }

    @Test
    fun extractGithubUrlAddsHttps() {
        val value = ScriptPluginAgentWebSearch.extractGithubUrl("仓库 github.com/owner/repo，谢谢")
        assertTrue(value != null && value.startsWith("https://github.com/owner/repo"))
        assertNull(ScriptPluginAgentWebSearch.extractGithubUrl("没有仓库"))
    }

    @Test
    fun githubRepositoryFromQueryParsesForms() {
        val fromUrl = ScriptPluginAgentWebSearch.githubRepositoryFromQuery("https://github.com/Owner/Repo/tree/main")
        assertEquals("Owner", fromUrl?.owner)
        assertEquals("Repo", fromUrl?.name)

        val bare = ScriptPluginAgentWebSearch.githubRepositoryFromQuery("owner/repo")
        assertEquals("owner", bare?.owner)
        assertEquals("repo", bare?.name)

        val gitSuffix = ScriptPluginAgentWebSearch.githubRepositoryFromQuery("github.com/owner/repo.git")
        assertEquals("repo", gitSuffix?.name)

        assertNull(ScriptPluginAgentWebSearch.githubRepositoryFromQuery("v1/repo"))
        assertNull(ScriptPluginAgentWebSearch.githubRepositoryFromQuery("没有仓库信息"))
    }

    @Test
    fun unwrapSearchUrlDecodesDuckDuckGoRedirect() {
        assertEquals(
            "https://example.com/a",
            ScriptPluginAgentWebSearch.unwrapSearchUrl(
                "https://duckduckgo.com/?q=x&uddg=https%3A%2F%2Fexample.com%2Fa"
            )
        )
        assertEquals("https://example.com/a", ScriptPluginAgentWebSearch.unwrapSearchUrl("//example.com/a"))
        assertNull(ScriptPluginAgentWebSearch.unwrapSearchUrl("not a url"))
    }

    @Test
    fun validatePublicHostRejectsLocalNames() {
        assertTrue(ScriptPluginAgentWebSearch.validatePublicHost(host("http://localhost/x"))!!.contains("本地"))
        assertTrue(ScriptPluginAgentWebSearch.validatePublicHost(host("http://service.local/"))!!.contains("本地"))
        assertTrue(ScriptPluginAgentWebSearch.validatePublicHost(host("http://db.internal/"))!!.contains("本地"))
        assertNull(ScriptPluginAgentWebSearch.validatePublicHost(host("https://example.com/x")))
    }

    @Test
    fun ipLiteralDetection() {
        assertTrue(ScriptPluginAgentWebSearch.isIpLiteral("1.2.3.4"))
        assertTrue(ScriptPluginAgentWebSearch.isIpLiteral("[::1]"))
        assertTrue(ScriptPluginAgentWebSearch.isIpLiteral("::1"))
        assertFalse(ScriptPluginAgentWebSearch.isIpLiteral("example.com"))
        assertFalse(ScriptPluginAgentWebSearch.isIpLiteral(""))
    }

    @Test
    fun ipv4ParsingValidatesOctets() {
        assertEquals("10.0.0.1", ScriptPluginAgentWebSearch.parseIpv4Address("10.0.0.1")?.hostAddress)
        assertNull(ScriptPluginAgentWebSearch.parseIpv4Address("999.1.1.1"))
        assertNull(ScriptPluginAgentWebSearch.parseIpv4Address("1.2.3"))
        assertNull(ScriptPluginAgentWebSearch.parseIpv4Address("a.b.c.d"))
    }

    @Test
    fun privateAddressesAreDetected() {
        listOf(
            "127.0.0.1", "10.1.2.3", "172.16.5.4", "192.168.1.1",
            "169.254.1.1", "0.0.0.0", "224.0.0.1", "::1", "fc00::1", "fd12::1"
        ).forEach { value ->
            assertTrue("应判定为内网/保留地址: " + value, ScriptPluginAgentWebSearch.isPrivateAddress(InetAddress.getByName(value)))
        }
        assertFalse(ScriptPluginAgentWebSearch.isPrivateAddress(InetAddress.getByName("8.8.8.8")))
        assertFalse(ScriptPluginAgentWebSearch.isPrivateAddress(InetAddress.getByName("2001:db8::1")))
    }

    @Test
    fun syntheticProxyAddressIsRecognized() {
        assertTrue(ScriptPluginAgentWebSearch.isSyntheticPublicProxyAddress(InetAddress.getByName("fdfe:dcba:9876::1")))
        assertFalse(ScriptPluginAgentWebSearch.isSyntheticPublicProxyAddress(InetAddress.getByName("2001:db8::1")))
    }
}
