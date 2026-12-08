package h.Hchat.hooks.items.hchatextra

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.utils.KavaReflector

/** 联系人资料页“历史发言记录”入口和设置页 Preference 注入。 */
internal object HchatExtraGroupHistory {
    private const val PREF_GROUP_MEMBER_HISTORY = "hchat_group_member_history"
    private const val PREF_PROFILE_ID = "hchat_profile_id"
    private var injecting = false

    fun installFromList(activity: Activity, context: FeatureContext) {
        val listView = HchatExtraPreferences.findListView(activity.window?.decorView as? ViewGroup)
        val adapter = listView?.adapter
        if (adapter != null) {
            if (inject(activity, adapter, context)) return
        }
        inject(activity, null, context)
    }

    fun inject(activity: Activity, adapter: Any?, context: FeatureContext): Boolean {
        val groupId = resolveGroupId(activity)
        if (!groupId.endsWith("@chatroom") && !groupId.endsWith("@im.chatroom")) return false
        if (!isGroupMemberProfile(activity, groupId)) return false
        val memberId = currentWxId(activity) ?: return false
        if (memberId.endsWith("@chatroom") || memberId == groupId) return false
        if (adapter != null && injectByAdapter(activity, adapter, context)) return true
        val screen = KavaReflector.invokeMethod(activity, "getPreferenceScreen") ?: return false
        val existing = HchatExtraPreferences.findPreference(screen, PREF_GROUP_MEMBER_HISTORY)
        if (existing != null) {
            setPreferenceClick(existing, activity, context)
            notifyPreferenceChanged(screen)
            return true
        }
        val prefClass = KavaReflector.loadClass(
            "com.tencent.mm.ui.base.preference.Preference",
            context.hostClassLoader()
        ) ?: return false
        val pref = KavaReflector.newInstance(
            KavaReflector.findConstructor(prefClass, Context::class.java),
            activity
        ) ?: return false
        HchatExtraPreferences.setPreferenceKey(pref, PREF_GROUP_MEMBER_HISTORY)
        HchatExtraPreferences.setPreferenceTitle(pref, "历史发言记录")
        setPreferenceClick(pref, activity, context)
        val added = HchatExtraPreferences.addPreference(screen, pref, screenInsertionIndex(screen))
        if (added) notifyPreferenceChanged(screen)
        return added
    }

    fun clickedPreference(args: Array<Any?>?): Any? {
        val pref = args?.getOrNull(1)?.takeIf { isHistoryPreference(it) }
        if (pref != null) return pref
        return args?.firstOrNull { isHistoryPreference(it) }
    }

    fun open(activity: Activity, context: FeatureContext) {
        val groupId = resolveGroupId(activity)
        if (!groupId.endsWith("@chatroom") && !groupId.endsWith("@im.chatroom")) return
        val memberId = currentWxId(activity) ?: return
        if (memberId.endsWith("@chatroom") || memberId == groupId) return
        val clazz = KavaReflector.loadClass(
            "com.tencent.mm.chatroom.ui.SelectedMemberChattingRecordUI",
            context.hostClassLoader()
        ) ?: return
        activity.startActivity(Intent(activity, clazz).apply {
            putExtra("RoomInfo_Id", groupId)
            putExtra("room_member", memberId)
            putExtra("title", "查看群成员消息历史")
        })
    }

    private fun injectByAdapter(activity: Activity, adapter: Any, context: FeatureContext): Boolean {
        HchatExtraPreferences.findAdapterPreference(adapter, PREF_GROUP_MEMBER_HISTORY, "历史发言记录")?.let { pref ->
            HchatExtraPreferences.setPreferenceKey(pref, PREF_GROUP_MEMBER_HISTORY)
            HchatExtraPreferences.setPreferenceTitle(pref, "历史发言记录")
            HchatExtraPreferences.setPreferenceSummary(pref, "")
            setPreferenceClick(pref, activity, context)
            ensureAdapterPreferenceIndex(adapter, pref, adapterInsertionIndex(adapter, pref))
            return true
        }
        if (injecting) return false
        injecting = true
        val inserted = try {
            val prefClass = KavaReflector.loadClass(
                "com.tencent.mm.ui.base.preference.Preference",
                context.hostClassLoader()
            ) ?: return false
            val pref = KavaReflector.newInstance(
                KavaReflector.findConstructor(prefClass, Context::class.java),
                activity
            ) ?: return false
            HchatExtraPreferences.setPreferenceKey(pref, PREF_GROUP_MEMBER_HISTORY)
            HchatExtraPreferences.setPreferenceTitle(pref, "历史发言记录")
            HchatExtraPreferences.setPreferenceSummary(pref, "")
            setPreferenceClick(pref, activity, context)
            HchatExtraPreferences.copyLayoutResource(HchatExtraPreferences.firstAdapterPreference(adapter), pref)
            val index = adapterInsertionIndex(adapter, null)
            HchatExtraPreferences.methodsRecursive(adapter.javaClass).any { method ->
                method.parameterTypes.size == 2 &&
                    method.parameterTypes[1] == Integer.TYPE &&
                    method.parameterTypes[0].isAssignableFrom(pref.javaClass) &&
                    KavaReflector.invokeSuccessfully(method, adapter, pref, index)
            }
        } finally {
            injecting = false
        }
        if (!inserted) return false
        notifyAdapterChanged(adapter)
        return true
    }

    private fun isHistoryPreference(pref: Any?): Boolean {
        if (pref == null) return false
        return HchatExtraPreferences.preferenceKey(pref) == PREF_GROUP_MEMBER_HISTORY ||
            HchatExtraPreferences.preferenceTitle(pref) == "历史发言记录"
    }

    private fun setPreferenceClick(pref: Any, activity: Activity?, context: FeatureContext) {
        if (activity == null) return
        HchatExtraPreferences.methodsRecursive(pref.javaClass)
            .firstOrNull { method ->
                method.parameterTypes.size == 1 &&
                    View.OnClickListener::class.java.isAssignableFrom(method.parameterTypes[0]) &&
                    method.returnType == java.lang.Void.TYPE
            }
            ?.let { method ->
                KavaReflector.invoke(method, pref, View.OnClickListener {
                    open(activity, context)
                })
            }
    }

    private fun ensureAdapterPreferenceIndex(adapter: Any, pref: Any, targetIndex: Int): Boolean {
        val currentIndex = HchatExtraPreferences.adapterPreferenceIndex(adapter, pref) ?: return false
        val boundedTarget = targetIndex.coerceIn(0, (HchatExtraPreferences.adapterCount(adapter) - 1).coerceAtLeast(0))
        if (currentIndex == boundedTarget) return true
        if (!HchatExtraPreferences.removePreference(adapter, pref)) return false
        return HchatExtraPreferences.addPreference(
            adapter,
            pref,
            targetIndex.coerceIn(0, HchatExtraPreferences.adapterCount(adapter).coerceAtLeast(0))
        )
    }

    private fun adapterInsertionIndex(adapter: Any, ignored: Any?): Int {
        val count = HchatExtraPreferences.adapterCount(adapter)
        var ignoredBefore = 0
        for (i in 0 until count) {
            val pref = HchatExtraPreferences.adapterPreferenceAt(adapter, i)
            if (pref === ignored) {
                ignoredBefore++
                continue
            }
            val adjustedIndex = i - ignoredBefore
            if (isProfileIdPreference(pref)) return adjustedIndex + 1
            val key = HchatExtraPreferences.preferenceKey(pref)
            if (isProfileBusinessPreference(pref, key)) return adjustedIndex
        }
        return (count - ignoredBefore).coerceAtLeast(0)
    }

    private fun screenInsertionIndex(screen: Any): Int {
        val count = HchatExtraPreferences.adapterCount(screen)
        for (i in 0 until count) {
            if (isProfileIdPreference(HchatExtraPreferences.adapterPreferenceAt(screen, i))) return i + 1
        }
        for (i in 0 until count) {
            val pref = HchatExtraPreferences.adapterPreferenceAt(screen, i)
            if (isProfileBusinessPreference(pref, HchatExtraPreferences.preferenceKey(pref))) return i
        }
        return count.coerceAtLeast(0)
    }

    private fun isProfileIdPreference(pref: Any?): Boolean {
        if (pref == null) return false
        if (HchatExtraPreferences.preferenceKey(pref) == PREF_PROFILE_ID) return true
        return HchatExtraPreferences.preferenceTitle(pref).trim().startsWith("ID:")
    }

    private fun isProfileBusinessPreference(pref: Any?, key: String): Boolean {
        if (key == "contact_info_sns" || key == "contact_info_more" || key.contains("permission")) return true
        val title = HchatExtraPreferences.preferenceTitle(pref)
        return title.contains("设置备注") ||
            title.contains("标签") ||
            title.contains("朋友圈") ||
            title.contains("添加到通讯录")
    }

    private fun notifyAdapterChanged(adapter: Any) {
        injecting = true
        try {
            KavaReflector.invokeMethod(adapter, "notifyDataSetChanged")
            HchatExtraPreferences.methodsRecursive(adapter.javaClass)
                .firstOrNull { it.name == "notifyDataSetChanged" && it.parameterTypes.isEmpty() }
                ?.let { KavaReflector.invoke(it, adapter) }
        } finally {
            injecting = false
        }
    }

    private fun notifyPreferenceChanged(screen: Any) {
        KavaReflector.invokeMethod(screen, "notifyDataSetChanged")
        HchatExtraPreferences.methodsRecursive(screen.javaClass)
            .firstOrNull { it.name == "notifyDataSetChanged" && it.parameterTypes.isEmpty() }
            ?.let { KavaReflector.invoke(it, screen) }
    }

    private fun resolveGroupId(activity: Activity): String {
        val current = runCatching { WeChatApis.chatPage()?.currentTalker() }.getOrNull().orEmpty()
        if (current.endsWith("@chatroom") || current.endsWith("@im.chatroom")) return current
        val intent = activity.intent ?: return ""
        for (key in arrayOf("Contact_ChatRoomId", "Chat_User", "RoomInfo_Id")) {
            val value = intent.getStringExtra(key).orEmpty()
            if (value.endsWith("@chatroom") || value.endsWith("@im.chatroom")) return value
        }
        return ""
    }

    private fun currentWxId(activity: Activity): String? {
        val intent = activity.intent ?: return null
        return listOf(
            "Contact_User",
            "RoomInfo_Id",
            "room_name",
            "Contact_ChatRoomId",
            "Chat_User"
        ).firstNotNullOfOrNull { key ->
            intent.getStringExtra(key)?.takeIf { it.isNotBlank() }
        }
    }

    private fun isGroupMemberProfile(activity: Activity, groupId: String): Boolean {
        val intent = activity.intent ?: return false
        if (intent.getStringExtra("Contact_ChatRoomId") == groupId) return true
        if (intent.getStringExtra("Chat_User") == groupId) return true
        if (intent.getStringExtra("Contact_User") == groupId) return false
        return intent.getStringExtra("Contact_ChatRoomId")?.endsWith("@chatroom") == true ||
            intent.getStringExtra("Chat_User")?.endsWith("@chatroom") == true
    }
}
