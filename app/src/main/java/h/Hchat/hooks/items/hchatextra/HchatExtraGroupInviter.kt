package h.Hchat.hooks.items.hchatextra

import android.app.Activity
import android.view.ViewGroup
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector

/** 群成员资料页显示「邀请人」。与历史发言记录开关相互独立。 */
internal object HchatExtraGroupInviter {
    private const val PREF_KEY = "hchat_group_member_inviter"
    private const val PREF_TITLE = "邀请人"
    private const val TAG = "[Hchat:GroupInviter]"
    private const val PREF_GROUP_MEMBER_HISTORY = "hchat_group_member_history"
    private const val PREF_PROFILE_ID = "hchat_profile_id"
    private var injecting = false

    fun installFromList(activity: Activity, context: FeatureContext) {
        val listView = HchatExtraPreferences.findListView(activity.window?.decorView as? ViewGroup)
        val adapter = listView?.adapter
        if (adapter != null) {
            inject(activity, adapter, context)
            return
        }
        inject(activity, null, context)
    }

    fun inject(activity: Activity, adapter: Any?, context: FeatureContext): Boolean {
        val groupId = WeChatApis.chatPage()?.currentTalker().orEmpty()
        if (!groupId.endsWith("@chatroom") && !groupId.endsWith("@im.chatroom")) return false
        if (!isGroupMemberProfile(activity, groupId)) return false
        val memberId = currentWxId(activity) ?: return false
        if (memberId.endsWith("@chatroom") || memberId == groupId) return false
        val chatrooms = runCatching { WeChatApis.contact().chatrooms() }.getOrNull() ?: return false
        val inviterId = runCatching { chatrooms.getMemberInviter(groupId, memberId) }.getOrNull().orEmpty()
        val summary = inviterDisplayName(chatrooms, groupId, inviterId, memberId)
        if (adapter != null) {
            if (injectByAdapter(activity, adapter, context, summary)) {
                HLog.d(TAG + " inject: group=" + groupId + " member=" + memberId + " inviter=" + inviterId)
                return true
            }
        }
        val screen = KavaReflector.invokeMethod(activity, "getPreferenceScreen") ?: return false
        val added = injectByScreen(activity, screen, summary)
        if (added) {
            HLog.d(TAG + " inject: group=" + groupId + " member=" + memberId + " inviter=" + inviterId)
        }
        return added
    }

    private fun inviterDisplayName(chatrooms: Any, groupId: String, inviterId: String, memberId: String): String {
        if (inviterId.isBlank()) return "无记录（群主或自行进群）"
        if (inviterId == memberId) return "自行进群"
        val contactName = runCatching {
            WeChatApis.contact().contacts()?.getContact(inviterId)?.displayName().orEmpty()
        }.getOrNull().orEmpty()
        if (contactName.isNotBlank()) return contactName
        val groupNick = runCatching {
            val method = chatrooms.javaClass.methods.firstOrNull {
                it.name == "getMemberDisplayName" && it.parameterTypes.size == 2
            }
            method?.invoke(chatrooms, groupId, inviterId) as? String
        }.getOrNull().orEmpty()
        return groupNick.ifBlank { inviterId }
    }

    private fun injectByAdapter(activity: Activity, adapter: Any, context: FeatureContext, summary: String): Boolean {
        val existing = HchatExtraPreferences.findAdapterPreference(adapter, PREF_KEY, PREF_TITLE)
        if (existing != null) {
            HchatExtraPreferences.setPreferenceKey(existing, PREF_KEY)
            HchatExtraPreferences.setPreferenceTitle(existing, PREF_TITLE)
            HchatExtraPreferences.setPreferenceSummary(existing, summary)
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
                KavaReflector.findConstructor(prefClass, android.content.Context::class.java),
                activity
            ) ?: return false
            HchatExtraPreferences.setPreferenceKey(pref, PREF_KEY)
            HchatExtraPreferences.setPreferenceTitle(pref, PREF_TITLE)
            HchatExtraPreferences.setPreferenceSummary(pref, summary)
            HchatExtraPreferences.copyLayoutResource(HchatExtraPreferences.firstAdapterPreference(adapter), pref)
            val index = adapterInsertionIndex(adapter)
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
        runCatching {
            adapter.javaClass.methods.firstOrNull {
                it.name == "notifyDataSetChanged" && it.parameterTypes.isEmpty()
            }?.invoke(adapter)
        }
        return true
    }

    private fun injectByScreen(activity: Activity, screen: Any, summary: String): Boolean {
        val existing = HchatExtraPreferences.findPreference(screen, PREF_KEY)
        if (existing != null) {
            HchatExtraPreferences.setPreferenceTitle(existing, PREF_TITLE)
            HchatExtraPreferences.setPreferenceSummary(existing, summary)
            return true
        }
        val prefClass = KavaReflector.loadClass(
            "com.tencent.mm.ui.base.preference.Preference",
            WeChatApis::class.java.classLoader
        ) ?: return false
        val pref = KavaReflector.newInstance(
            KavaReflector.findConstructor(prefClass, android.content.Context::class.java),
            activity
        ) ?: return false
        HchatExtraPreferences.setPreferenceKey(pref, PREF_KEY)
        HchatExtraPreferences.setPreferenceTitle(pref, PREF_TITLE)
        HchatExtraPreferences.setPreferenceSummary(pref, summary)
        val added = HchatExtraPreferences.addPreference(screen, pref, screenInsertionIndex(screen))
        if (added) {
            runCatching {
                KavaReflector.invokeMethod(screen, "notifyDataSetChanged")
            }
        }
        return added
    }

    private fun adapterInsertionIndex(adapter: Any): Int {
        val count = HchatExtraPreferences.adapterCount(adapter)
        for (i in 0 until count) {
            val key = HchatExtraPreferences.preferenceKey(HchatExtraPreferences.adapterPreferenceAt(adapter, i))
            if (key == PREF_GROUP_MEMBER_HISTORY) return i + 1
        }
        for (i in 0 until count) {
            val key = HchatExtraPreferences.preferenceKey(HchatExtraPreferences.adapterPreferenceAt(adapter, i))
            if (key == PREF_PROFILE_ID) return i + 1
        }
        return count.coerceAtLeast(0)
    }

    private fun screenInsertionIndex(screen: Any): Int {
        val count = HchatExtraPreferences.adapterCount(screen)
        for (i in 0 until count) {
            val key = HchatExtraPreferences.preferenceKey(HchatExtraPreferences.adapterPreferenceAt(screen, i))
            if (key == PREF_GROUP_MEMBER_HISTORY) return i + 1
        }
        for (i in 0 until count) {
            val key = HchatExtraPreferences.preferenceKey(HchatExtraPreferences.adapterPreferenceAt(screen, i))
            if (key == PREF_PROFILE_ID) return i + 1
        }
        return count.coerceAtLeast(0)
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
