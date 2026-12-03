package h.Hchat.hooks.core

import android.content.Context
import java.lang.reflect.Member
import java.lang.reflect.Method

interface HookParam {
    val executable: Member?
    val thisObject: Any?
    val args: Array<Any?>
    var result: Any?
    var throwable: Throwable?
    val hasThrowable: Boolean get() = throwable != null
}

interface HookCallback {
    fun before(param: HookParam) {}
    fun after(param: HookParam) {}
}

class FixtureHookParam(
    override val executable: Member?,
    override val thisObject: Any?,
    override var result: Any?,
    override var throwable: Throwable? = null
) : HookParam {
    override val args: Array<Any?> = emptyArray()
}

class FeatureContext {
    fun hostClassLoader() = javaClass.classLoader!!
    fun hostContext() = Context()
}

class HookRegistry private constructor() {
    private data class Handle(val callback: HookCallback)
    private val hooks = linkedMapOf<Member, MutableList<Handle>>()
    var failOn: String? = null
    var unhooks = 0
        private set
    val count get() = hooks.values.sumOf { it.size }

    fun hook(method: Member, callback: HookCallback): Any {
        if (method.name == failOn) error("Simulated hook failure: " + method.name)
        val handle = Handle(callback)
        hooks.getOrPut(method) { arrayListOf() }.add(handle)
        return handle
    }

    fun unhookHandle(handle: Any?) {
        val target = handle as? Handle ?: return
        hooks.values.forEach { it.remove(target) }
        unhooks++
    }

    fun invoke(owner: Any, method: Method): Any? {
        val result = method.invoke(owner)
        val param = FixtureHookParam(method, owner, result)
        hooks[method]?.toList()?.forEach { it.callback.after(param) }
        return param.result
    }

    fun dispatch(owner: Any, method: Method, result: Any?, error: Throwable? = null) {
        val param = FixtureHookParam(method, owner, result, error)
        hooks[method]?.toList()?.forEach { it.callback.after(param) }
    }

    fun reset() {
        hooks.clear()
        failOn = null
        unhooks = 0
    }

    companion object {
        private val registry = HookRegistry()
        fun get() = registry
    }
}
