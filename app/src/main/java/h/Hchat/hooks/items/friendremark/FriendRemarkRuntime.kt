package h.Hchat.hooks.items.friendremark

import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector
import java.lang.reflect.Method
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 好友申请通过后自动写备注；覆盖手动同意与模块自动通过两种入口。 */
internal class FriendRemarkRuntime(
    private val context: FeatureContext,
    private val logger: (String, Throwable?) -> Unit
) {
    private val prefs = FriendRemarkSettings.preferences(context.hostContext())
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Hchat-FriendRemark").apply { isDaemon = true }
    }
    private val recent = ConcurrentHashMap<String, Long>()
    @Volatile private var installed = false

    fun install(): Boolean {
        if (installed) return true
        val verifyClass = context.dexBridgeHolder().dexFinder?.verifyUserClass
        if (verifyClass == null) {
            HLog.e(TAG + " verifyUserClass 未定位，稍后重试")
            return false
        }
        var hooked = 0
        for (method in methodsNamed(verifyClass, "onGYNetEnd")) {
            if (method.parameterTypes.size < 3) continue
            runCatching {
                HookRegistry.get().hook(KavaReflector.accessible(method) ?: method, object : HookCallback {
                    override fun after(param: HookParam) {
                        if (!FriendRemarkSettings.isEnabled(prefs)) return
                        val args = param.args ?: return
                        val errType = (args.getOrNull(0) as? Number)?.toInt() ?: return
                        val errCode = (args.getOrNull(1) as? Number)?.toInt() ?: return
                        if (errType != 0 || errCode != 0) return
                        val scene = param.thisObject ?: return
                        val wxid = resolveWxid(scene) ?: return
                        HLog.d(TAG + " verify ok: wxid=" + wxid + " scene=" + scene.javaClass.simpleName)
                        scheduleRemark(wxid)
                    }
                })
                hooked++
            }.onFailure { logger("Hook 好友申请结果失败", it) }
        }
        if (hooked == 0) {
            HLog.e(TAG + " 未找到 onGYNetEnd，稍后重试")
            return false
        }
        installed = true
        HLog.d(TAG + " 安装完成 hooks=" + hooked + " class=" + verifyClass.name)
        return true
    }

    fun destroy() {
        executor.shutdownNow()
    }

    private fun methodsNamed(clazz: Class<*>, name: String): List<Method> {
        val result = ArrayList<Method>()
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            current.declaredMethods.filterTo(result) { it.name == name }
            current = current.superclass
        }
        return result
    }

    /** 从 NetSceneVerifyUser 实例里取出 wxid：优先联系人库可解析的字符串字段。 */
    private fun resolveWxid(scene: Any): String? {
        val contacts = WeChatApis.contact().contacts()
        val candidates = ArrayList<String>()
        var current: Class<*>? = scene.javaClass
        var depth = 0
        while (current != null && current != Any::class.java && depth < 4) {
            for (field in runCatching { KavaReflector.declaredFields(current) }.getOrDefault(emptyList())) {
                if (field.type != String::class.java) continue
                val value = runCatching {
                    field.isAccessible = true
                    field.get(scene) as? String
                }.getOrNull()?.trim().orEmpty()
                if (value.isEmpty() || value.length > 64) continue
                candidates.add(value)
            }
            current = current.superclass
            depth++
        }
        val existing = candidates.firstOrNull { contacts?.getContact(it) != null }
        if (existing != null) return existing
        return candidates.firstOrNull { it.startsWith("wxid_") }
            ?: candidates.firstOrNull { it.matches(Regex("[A-Za-z][A-Za-z0-9_-]{4,31}")) }
    }

    private fun scheduleRemark(wxid: String) {
        val now = System.currentTimeMillis()
        val previous = recent.put(wxid, now)
        if (previous != null && now - previous < 10_000L) return
        val waitSeconds = FriendRemarkSettings.waitSeconds(prefs)
        executor.execute {
            runCatching { applyWhenReady(wxid, waitSeconds) }.onFailure {
                logger("好友备注写入异常: wxid=" + wxid, it)
            }
        }
    }

    private fun applyWhenReady(wxid: String, waitSeconds: Int) {
        val contacts = WeChatApis.contact().contacts() ?: return
        val deadline = System.currentTimeMillis() + waitSeconds * 1000L
        var contact = contacts.getContact(wxid)
        while (contact == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(500L)
            contact = contacts.getContact(wxid)
        }
        if (contact == null) {
            HLog.e(TAG + " 联系人在等待窗口内未入库: wxid=" + wxid)
            return
        }
        if (!FriendRemarkSettings.isEnabled(prefs)) return
        if (FriendRemarkSettings.onlyIfEmpty(prefs) && contact.remarkName.isNotBlank()) {
            HLog.d(TAG + " 已有备注，跳过: wxid=" + wxid + " remark=" + contact.remarkName)
            return
        }
        val remark = renderTemplate(FriendRemarkSettings.template(prefs), wxid, contact.nickname, contact.customWxId)
        if (remark.isBlank()) {
            HLog.e(TAG + " 模板渲染为空，跳过: wxid=" + wxid)
            return
        }
        val ok = runCatching { contacts.modifyContactRemark(wxid, remark) }.getOrDefault(false)
        if (ok) {
            HLog.d(TAG + " 写入备注成功: wxid=" + wxid + " remark=" + remark)
        } else {
            HLog.e(TAG + " 写入备注失败: wxid=" + wxid + " remark=" + remark)
        }
    }

    private fun renderTemplate(template: String, wxid: String, nickname: String, alias: String): String {
        var text = template
        text = text.replace("{nickname}", nickname)
        text = text.replace("{wxid}", wxid)
        text = text.replace("{alias}", alias)
        val datePattern = Regex("\\{date:([^}]+)}")
        text = datePattern.replace(text) { match ->
            val pattern = match.groupValues[1].ifBlank { "yyMMdd" }
            runCatching { SimpleDateFormat(pattern, Locale.CHINA).format(Date()) }.getOrDefault("")
        }
        text = text.replace("{date}", SimpleDateFormat("yyMMdd", Locale.CHINA).format(Date()))
        return text.trim()
    }

    companion object {
        private const val TAG = "[Hchat:FriendRemark]"
    }
}
