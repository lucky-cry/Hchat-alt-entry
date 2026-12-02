package h.Hchat.dexkit.locators

import h.Hchat.utils.HLog

/**
 * 定位层统一诊断。
 *
 * 约定：命中不刷屏；未命中/异常时输出域与调用点，微信升级后可直接 grep
 * [Hchat:DexKit] locate.miss 找到失效的具体定位。
 */
internal object DexLocate {
    private const val TAG = "[Hchat:DexKit]"

    fun <T> guard(domain: String, result: List<T>): List<T> {
        if (result.isEmpty()) miss(domain)
        return result
    }

    fun miss(domain: String) {
        HLog.e("$TAG locate.miss: domain=$domain caller=${caller()}")
    }

    fun error(domain: String, error: Throwable) {
        HLog.e("$TAG locate.error: domain=$domain caller=${caller()}", error)
    }

    private fun caller(): String {
        val stack = Throwable().stackTrace
        val frame = stack.firstOrNull {
            it.className.contains("Locator") && !it.className.contains("DexLocate")
        } ?: return "?"
        return frame.className.substringAfterLast('.') + "." + frame.methodName
    }
}
