package h.Hchat.hooks.items.hchatextra

import android.app.Activity
import android.content.Context
import android.view.ViewGroup
import h.Hchat.utils.KavaReflector
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 微信设置页 Preference/Adapter 的通用反射操作。 */
internal object HchatExtraPreferences {
    private const val PREF_GROUP_MEMBER_HISTORY = "hchat_group_member_history"

    fun preferenceKey(pref: Any?): String {
        if (pref == null) return ""
        for (name in arrayOf("r", "q")) {
            (KavaReflector.readField(pref, name) as? String)
                ?.takeIf { it.isNotBlank() }
                ?.let { return it }
        }
        KavaReflector.declaredFields(pref.javaClass).forEach { field ->
            if (field.type == String::class.java) {
                val value = KavaReflector.readField(field, pref) as? String
                if (!value.isNullOrBlank() && value == PREF_GROUP_MEMBER_HISTORY) return value
            }
        }
        return KavaReflector.invokeMethod(pref, "getKey") as? String ?: ""
    }

    fun findPreference(screen: Any, key: String): Any? {
        return methodsRecursive(screen.javaClass).firstNotNullOfOrNull { method ->
            if (method.parameterTypes.size == 1 &&
                method.parameterTypes[0] == String::class.java &&
                method.returnType.name.contains("Preference")
            ) {
                KavaReflector.invoke(method, screen, key)?.takeIf { preferenceKey(it) == key }
            } else null
        }
    }

    fun setPreferenceKey(pref: Any, key: String) {
        KavaReflector.invokeMethod(pref, "setKey", key)
        KavaReflector.writeField(pref, "r", key)
        KavaReflector.writeField(pref, "q", key)
        KavaReflector.declaredFields(pref.javaClass)
            .firstOrNull { it.type == String::class.java && !Modifier.isFinal(it.modifiers) }
            ?.let { KavaReflector.writeField(it, pref, key) }
    }

    fun setPreferenceTitle(pref: Any, title: String) {
        setPreferenceText(pref, title, preferSecond = true)
    }

    fun setPreferenceSummary(pref: Any, summary: String) {
        setPreferenceText(pref, summary, preferSecond = false)
    }

    fun setPreferenceText(pref: Any, text: String, preferSecond: Boolean) {
        if (preferSecond) {
            KavaReflector.writeField(pref, "i", text)
            KavaReflector.writeField(pref, "h", text)
        } else {
            KavaReflector.writeField(pref, "n", text)
            KavaReflector.writeField(pref, "m", text)
        }
        val methods = methodsRecursive(pref.javaClass)
            .filter {
                it.parameterTypes.size == 1 &&
                    (it.parameterTypes[0].isAssignableFrom(String::class.java) ||
                        it.parameterTypes[0].isAssignableFrom(CharSequence::class.java)) &&
                    it.returnType == java.lang.Void.TYPE
            }
        val method = if (preferSecond) methods.getOrNull(1) ?: methods.firstOrNull() else methods.firstOrNull()
        KavaReflector.invoke(method, pref, text)
    }

    fun preferenceTitle(pref: Any?): String {
        if (pref == null) return ""
        for (name in arrayOf("i", "h")) {
            (KavaReflector.readField(pref, name) as? CharSequence)
                ?.toString()
                ?.takeIf { it.isNotBlank() }
                ?.let { return it }
        }
        return methodsRecursive(pref.javaClass).firstNotNullOfOrNull { method ->
            if (method.parameterTypes.isEmpty() && CharSequence::class.java.isAssignableFrom(method.returnType)) {
                (KavaReflector.invoke(method, pref) as? CharSequence)?.toString()?.takeIf { it.isNotBlank() }
            } else null
        }.orEmpty()
    }

    fun firstAdapterPreference(adapter: Any): Any? {
        val count = adapterCount(adapter)
        for (i in 0 until count) {
            adapterPreferenceAt(adapter, i)?.let { return it }
        }
        return null
    }

    fun findAdapterPreference(adapter: Any, key: String, title: String? = null): Any? {
        val count = adapterCount(adapter)
        for (i in 0 until count) {
            val pref = adapterPreferenceAt(adapter, i) ?: continue
            if (preferenceKey(pref) == key || (!title.isNullOrBlank() && preferenceTitle(pref) == title)) return pref
        }
        return null
    }

    fun adapterPreferenceAt(adapter: Any, index: Int): Any? {
        return methodsRecursive(adapter.javaClass).firstNotNullOfOrNull { method ->
            if (method.name == "getItem" &&
                method.parameterTypes.size == 1 &&
                (method.parameterTypes[0] == Integer.TYPE || method.parameterTypes[0] == java.lang.Integer::class.java)
            ) {
                KavaReflector.invoke(method, adapter, index)
            } else null
        }
    }

    fun adapterCount(adapter: Any): Int {
        return methodsRecursive(adapter.javaClass).firstNotNullOfOrNull { method ->
            if (method.name == "getCount" && method.parameterTypes.isEmpty()) {
                (KavaReflector.invoke(method, adapter) as? Number)?.toInt()
            } else null
        } ?: 0
    }

    fun adapterPreferenceIndex(adapter: Any, target: Any): Int? {
        val count = adapterCount(adapter)
        for (i in 0 until count) {
            if (adapterPreferenceAt(adapter, i) === target) return i
        }
        return null
    }

    fun removePreference(adapter: Any, pref: Any): Boolean {
        return methodsRecursive(adapter.javaClass).any { method ->
            if (method.parameterTypes.size != 1 ||
                !method.parameterTypes[0].isAssignableFrom(pref.javaClass) ||
                (method.returnType != java.lang.Boolean.TYPE && method.returnType != java.lang.Boolean::class.java)
            ) {
                false
            } else {
                KavaReflector.invoke(method, adapter, pref) == true &&
                    adapterPreferenceIndex(adapter, pref) == null
            }
        }
    }

    fun addPreference(screen: Any, pref: Any, index: Int): Boolean {
        return methodsRecursive(screen.javaClass).any { method ->
            if (method.parameterTypes.size == 2 &&
                method.parameterTypes[1] == Integer.TYPE &&
                method.parameterTypes[0].isAssignableFrom(pref.javaClass)
            ) {
                KavaReflector.invokeSuccessfully(method, screen, pref, index)
            } else false
        }
    }

    fun copyLayoutResource(from: Any?, to: Any) {
        if (from == null) return
        val layout = KavaReflector.invokeMethod(from, "getLayoutResource") as? Number ?: return
        if (layout.toInt() == 0) return
        KavaReflector.invokeMethod(to, "setLayoutResource", layout.toInt())
    }

    fun findListView(group: ViewGroup?): android.widget.ListView? {
        if (group == null) return null
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child is android.widget.ListView) return child
            if (child is ViewGroup) findListView(child)?.let { return it }
        }
        return null
    }

    private fun methodsRecursive(clazz: Class<*>?): List<Method> {
        val methods = ArrayList<Method>()
        var current = clazz
        while (current != null && current != Any::class.java) {
            methods += KavaReflector.declaredMethods(current)
            current = current.superclass
        }
        return methods
    }
}
