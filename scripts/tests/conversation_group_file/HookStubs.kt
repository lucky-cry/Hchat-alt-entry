package h.Hchat.hooks.core

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge

/** 文件选择回归测试用的最小 Hook 桩：把 HookRegistry 转接到 XposedBridge 测试桩。 */
internal interface HookCallback {
    fun before(param: HookParam) {}
    fun after(param: HookParam) {}
}

internal class HookParam(
    val thisObject: Any? = null,
    val args: Array<Any?> = emptyArray(),
    val hasThrowable: Boolean = false
)

internal object HookRegistry {
    fun get(): HookRegistry = this

    fun hookAllMethods(clazz: Class<*>?, methodName: String, callback: HookCallback): List<Any> {
        val target = clazz ?: return emptyList()
        return XposedBridge.hookAllMethods(target, methodName, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                callback.after(HookParam(param.thisObject, param.args, param.hasThrowable()))
            }
        }).toList()
    }

    fun unhookHandle(handle: Any?) {
        (handle as? XC_MethodHook.Unhook)?.unhook()
    }
}
