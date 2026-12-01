package h.Hchat.hooks.items.conversationgroup

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.database.Cursor
import android.database.MatrixCursor
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ContextMenu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.widget.Adapter
import android.widget.AdapterView
import android.widget.TextView
import android.widget.Toast
import h.Hchat.hooks.core.HookCallback
import h.Hchat.hooks.core.HookParam
import h.Hchat.dexkit.DexMethodCache
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.api.conversation.WeChatConversationChangeApi
import h.Hchat.hooks.api.contact.WeChatChatroomChangeApi
import h.Hchat.hooks.api.contact.WeChatContactChangeApi
import h.Hchat.hooks.core.ConversationMenuExtensionRegistry
import h.Hchat.hooks.core.ConversationMenuExtensionTarget
import h.Hchat.hooks.core.FeatureContext
import h.Hchat.hooks.core.HookRegistry
import h.Hchat.hooks.items.quickcontactedit.ConversationMenuLocator
import h.Hchat.preferences.HchatStorage
import h.Hchat.utils.HLog
import h.Hchat.utils.KavaReflector
import org.json.JSONObject
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.security.MessageDigest
import androidx.recyclerview.widget.RecyclerView
import java.util.Collections
import java.util.LinkedHashMap
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal object ConversationGroupLocators {
    private const val TAG = "[Hchat:ConversationGroup]"
    private const val CACHE_PREFS = "Hchat_conversation_group_method_cache"
    private const val CACHE_QUERY = "main_conversation_query"
    private const val CACHE_SHARE_RECENT_ADAPTER_RESET = "share_recent_adapter_reset"
    private const val CACHE_SHARE_RECENT_FORWARD_QUERY = "share_recent_forward_query"
    private const val CACHE_PARENT_UPDATE = "conversation_parent_update"
    private const val CACHE_NATIVE_SET_PINNED = "conversation_set_placed_top"
    private const val CACHE_NATIVE_UNSET_PINNED = "conversation_unset_placed_top"
    private const val CACHE_NATIVE_HIDE_CONVERSATION = "hide_conversation"
    private const val CACHE_CLICK = "main_conversation_click"
    private const val CACHE_NATIVE_GROUP_QUERY = "fold_group_conversation_query"
    private const val CACHE_NATIVE_GROUP_CLICK = "fold_group_conversation_click"
    private const val CACHE_NATIVE_GROUP_REFRESH = "fold_group_adapter_refresh"
    private const val CACHE_NATIVE_GROUP_MARK_READ = "fold_group_mark_read"
    private const val CACHE_NATIVE_GROUP_STATUS_NOTIFY = "fold_group_status_notify"
    private const val CACHE_NATIVE_GROUP_MENU_CREATE = "fold_group_menu_create"
    private const val CACHE_NATIVE_GROUP_MENU_CLICK = "fold_group_menu_click"
    private const val QUERY_ANCHOR =
        "select unReadCount, status, isSend, conversationTime, rconversation.username, content"
    private const val SHARE_RECENT_ADAPTER_TAG = "MicroMsg.NewRecentConversationAdapter"
    private const val SHARE_RECENT_RESET_ANCHOR = "resetData: recent forward control switch on"
    private const val SHARE_RECENT_FORWARD_ORDER_ANCHOR =
        "order by case rconversation.username "
    private const val SHARE_RECENT_ERROR_LOG_COOLDOWN_MS = 10_000L
    private const val NATIVE_GROUP_QUERY_ANCHOR = "select * from rconversation where"
    private const val NATIVE_GROUP_PARENT_ANCHOR = "parentRef = '"
    private const val NATIVE_GROUP_REFRESH_ANCHOR = "conversationboxservice"
    private const val NATIVE_GROUP_MARK_READ_ANCHOR = "updateUnreadByTalker %s"
    private const val NATIVE_GROUP_STATUS_ANCHOR = "enterSession %s %s"
    private const val NATIVE_HIDDEN_PARENT = "hidden_conv_parent"
    private const val CLICK_ANCHOR = "null user at position = "
    private const val CLICK_TAG = "MicroMsg.ConversationClickListener"
    private const val NATIVE_GROUP_ACTIVITY =
        "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI"
    private const val NATIVE_GROUP_FRAGMENT =
        "com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI\$ConvBoxServiceConversationFmUI"
    private const val FRAGMENT_ACTIVITY_SUPPORT = "com.tencent.mm.ui.FragmentActivitySupport"
    private const val CONTACT_USER_EXTRA = "Contact_User"
    private const val NATIVE_GROUP_TAG = "MicroMsg.ConvBoxServiceConversationFmUI"
    private const val NATIVE_GROUP_PLACEHOLDER = "@placeholder_foldgroup"
    private const val VIRTUAL_PREFIX = "wxid_hchat_group_"
    private const val PARENT_PREFIX = "hchat_conv_group:"
    private const val KEY_ORIGINAL_PARENT_REFS = "original_parent_refs"
    private const val MENU_ITEM_ID = 0x48434752
    private const val MENU_TITLE = "聊天分组"
    private const val PAGE_MENU_ITEM_ID = 0x4843474D
    private const val PAGE_MENU_TITLE = "菜单"
    private const val CHILD_MENU_REMOVE_ID = 0x48434760
    private const val CHILD_MENU_MOVE_ID = 0x48434761
    private const val CHILD_MENU_PIN_ID = 0x48434762
    private const val CHILD_MENU_BOTTOM_ID = 0x48434764
    private const val CONVERSATION_TOP_FLAG = 1L shl 62
    private const val PARENT_FAILURE_HISTORY_MAX = 4096
    private const val PARENT_FAILURE_HISTORY_TTL_MS = 24 * 60 * 60 * 1000L

    fun locateQueryMethod(context: FeatureContext): Method? {
        HLog.d("$TAG locateQueryMethod 进入")
        // 8.0.80 的 m4.C 是主会话查询；先用已知方法，避免旧缓存
        // 校验失败后卡在 DexKit 查询。
        val known = runCatching {
            KavaReflector.findMethod(
                KavaReflector.loadClass("com.tencent.mm.storage.m4", context.hostClassLoader()),
                "C",
                java.lang.Integer.TYPE,
                List::class.java,
                String::class.java,
                java.lang.Boolean.TYPE,
                String::class.java
            )
        }.getOrNull()?.takeIf(::isQueryMethod)
        HLog.d("$TAG locateQueryMethod known=${known != null}")
        if (known != null) return known
        return loadCached(context, CACHE_QUERY, ::isQueryMethod) ?: locateAndCache(
            context,
            CACHE_QUERY,
            FindMethod().apply {
                matcher(MethodMatcher().apply {
                    declaredClass("com.tencent.mm.storage.", StringMatchType.Contains, false)
                    usingStrings(listOf(QUERY_ANCHOR, "parentRef is null", "message_fold"))
                })
            },
            ::isQueryMethod
        )
    }

    fun locateShareRecentAdapterResetMethod(context: FeatureContext): Method? {
        return loadCached(context, CACHE_SHARE_RECENT_ADAPTER_RESET, ::isShareRecentAdapterResetMethod)
            ?: locateAndCache(
                context,
                CACHE_SHARE_RECENT_ADAPTER_RESET,
                FindMethod().apply {
                    matcher(MethodMatcher().apply {
                        declaredClass(
                            "com.tencent.mm.ui.contact.",
                            StringMatchType.StartsWith,
                            false
                        )
                        usingStrings(
                            listOf(
                                SHARE_RECENT_ADAPTER_TAG,
                                "resetData",
                                SHARE_RECENT_RESET_ANCHOR
                            )
                        )
                    })
                },
                ::isShareRecentAdapterResetMethod
            )
    }

    fun locateShareRecentForwardQueryMethod(context: FeatureContext): Method? {
        return loadCached(
            context,
            CACHE_SHARE_RECENT_FORWARD_QUERY,
            ::isShareRecentForwardQueryMethod
        ) ?: locateAndCache(
            context,
            CACHE_SHARE_RECENT_FORWARD_QUERY,
            FindMethod().apply {
                matcher(MethodMatcher().apply {
                    declaredClass("com.tencent.mm.storage.", StringMatchType.StartsWith, false)
                    usingStrings(
                        listOf(
                            QUERY_ANCHOR,
                            SHARE_RECENT_FORWARD_ORDER_ANCHOR,
                            "conversationboxservice"
                        )
                    )
                })
            },
            ::isShareRecentForwardQueryMethod
        )
    }

    fun locateParentUpdateMethod(context: FeatureContext): Method? {
        return loadCached(context, CACHE_PARENT_UPDATE, ::isParentUpdateMethod) ?: locateAndCache(
            context,
            CACHE_PARENT_UPDATE,
            FindMethod().apply {
                matcher(MethodMatcher().apply {
                    declaredClass("com.tencent.mm.storage.", StringMatchType.Contains, false)
                    usingStrings(
                        listOf(
                            "Update rconversation set parentRef = '",
                            "' where 1 != 1 "
                        )
                    )
                })
            },
            ::isParentUpdateMethod
        )
    }

    fun locateNativeSetPinnedMethod(context: FeatureContext): Method? {
        return loadCached(context, CACHE_NATIVE_SET_PINNED, ::isNativePinnedUpdateMethod)
            ?: locateAndCache(
                context,
                CACHE_NATIVE_SET_PINNED,
                FindMethod().apply {
                    matcher(MethodMatcher().apply {
                        declaredClass("com.tencent.mm.storage.", StringMatchType.Contains, false)
                        usingEqStrings("[setPlacedTop] flag=%s result=%s")
                    })
                },
                ::isNativePinnedUpdateMethod
            )
    }

    fun locateNativeUnsetPinnedMethod(context: FeatureContext): Method? {
        return loadCached(context, CACHE_NATIVE_UNSET_PINNED, ::isNativePinnedUpdateMethod)
            ?: locateAndCache(
                context,
                CACHE_NATIVE_UNSET_PINNED,
                FindMethod().apply {
                    matcher(MethodMatcher().apply {
                        declaredClass("com.tencent.mm.storage.", StringMatchType.Contains, false)
                        usingEqStrings("unSetPlacedTop conversation failed")
                    })
                },
                ::isNativePinnedUpdateMethod
            )
    }

    fun locateClickMethod(context: FeatureContext): Method? {
        return loadCached(context, CACHE_CLICK, ::isClickMethod) ?: locateAndCache(
            context,
            CACHE_CLICK,
            FindMethod().apply {
                matcher(MethodMatcher().apply {
                    declaredClass("com.tencent.mm.ui.conversation.", StringMatchType.Contains, false)
                    usingStrings(listOf(CLICK_TAG, CLICK_ANCHOR))
                })
            },
            ::isClickMethod
        )
    }

    fun locateNativeGroupQueryMethod(context: FeatureContext): Method? {
        return loadCached(context, CACHE_NATIVE_GROUP_QUERY, ::isNativeGroupQueryMethod)
            ?: locateAndCache(
                context,
                CACHE_NATIVE_GROUP_QUERY,
                FindMethod().apply {
                    matcher(MethodMatcher().apply {
                        declaredClass("com.tencent.mm.storage.", StringMatchType.Contains, false)
                        usingStrings(listOf(NATIVE_GROUP_QUERY_ANCHOR, NATIVE_GROUP_PARENT_ANCHOR))
                    })
                },
                ::isNativeGroupQueryMethod
            )
    }

    fun locateNativeGroupClickMethod(context: FeatureContext): Method? {
        return loadCached(context, CACHE_NATIVE_GROUP_CLICK, ::isClickMethod) ?: locateAndCache(
            context,
            CACHE_NATIVE_GROUP_CLICK,
            FindMethod().apply {
                matcher(MethodMatcher().apply {
                    declaredClass("com.tencent.mm.ui.conversation.", StringMatchType.Contains, false)
                    usingStrings(
                        listOf(
                            NATIVE_GROUP_TAG,
                            "user should not be null. position:%d, size:%d",
                            "specific_chat_from_scene",
                            "chat_from_scene_for_group_chats"
                        )
                    )
                })
            },
            ::isClickMethod
        )
    }

    fun locateNativeGroupMenuMethods(context: FeatureContext): NativeGroupMenuMethods? {
        val prefs = DexMethodCache.prefs(context.hostContext(), CACHE_PREFS)
        val runtimeKey = DexMethodCache.runtimeKey(context.hostContext(), context.hostClassLoader())
        val cachedCreate = DexMethodCache.load(
            prefs,
            runtimeKey,
            context.hostClassLoader(),
            CACHE_NATIVE_GROUP_MENU_CREATE
        )
        val cachedClick = DexMethodCache.load(
            prefs,
            runtimeKey,
            context.hostClassLoader(),
            CACHE_NATIVE_GROUP_MENU_CLICK
        )
        if (cachedCreate != null && cachedClick != null &&
            nativeGroupMenuPairOwner(cachedCreate, cachedClick) != null
        ) {
            return NativeGroupMenuMethods(cachedCreate, cachedClick)
        }
        val methods = runCatching {
            val createCandidates = context.dexKitBridge().findMethod(
                FindMethod().apply {
                    matcher(MethodMatcher().apply {
                        declaredClass(
                            "com.tencent.mm.ui.conversation.",
                            StringMatchType.StartsWith,
                            false
                        )
                        name("onCreateContextMenu")
                        returnType("void")
                        paramTypes(
                            "android.view.ContextMenu",
                            "android.view.View",
                            "android.view.ContextMenu\$ContextMenuInfo"
                        )
                    })
                }
            ).mapNotNull {
                runCatching { it.getMethodInstance(context.hostClassLoader()) }.getOrNull()
            }.filter(::isNativeGroupMenuCreateMethod)
            val clickCandidates = context.dexKitBridge().findMethod(
                FindMethod().apply {
                    matcher(MethodMatcher().apply {
                        declaredClass(
                            "com.tencent.mm.ui.conversation.",
                            StringMatchType.StartsWith,
                            false
                        )
                        name("onMMMenuItemSelected")
                        returnType("void")
                        paramTypes("android.view.MenuItem", "int")
                    })
                }
            ).mapNotNull {
                runCatching { it.getMethodInstance(context.hostClassLoader()) }.getOrNull()
            }.filter(::isNativeGroupMenuClickMethod)
            createCandidates.flatMap { create ->
                clickCandidates.mapNotNull { click ->
                    nativeGroupMenuPairOwner(create, click)
                        ?.let { NativeGroupMenuMethods(create, click) }
                }
            }.distinctBy { it.create.toGenericString() + it.click.toGenericString() }
                .singleOrNull()
        }.onFailure {
            HLog.e("$TAG 定位微信原生分组长按菜单失败: ${it.message}", it)
        }.getOrNull()
        if (methods == null) {
            DexMethodCache.clear(prefs, runtimeKey, CACHE_NATIVE_GROUP_MENU_CREATE)
            DexMethodCache.clear(prefs, runtimeKey, CACHE_NATIVE_GROUP_MENU_CLICK)
            HLog.e("$TAG 微信原生分组长按菜单缺失或候选不唯一")
        } else {
            DexMethodCache.save(prefs, runtimeKey, CACHE_NATIVE_GROUP_MENU_CREATE, methods.create)
            DexMethodCache.save(prefs, runtimeKey, CACHE_NATIVE_GROUP_MENU_CLICK, methods.click)
        }
        return methods
    }

    fun locateNativeGroupRefreshMethod(context: FeatureContext): Method? {
        return loadCached(context, CACHE_NATIVE_GROUP_REFRESH, ::isNativeGroupRefreshMethod)
            ?: locateAndCache(
                context,
                CACHE_NATIVE_GROUP_REFRESH,
                FindMethod().apply {
                    matcher(MethodMatcher().apply {
                        declaredClass("com.tencent.mm.ui.conversation.", StringMatchType.Contains, false)
                        usingEqStrings(NATIVE_GROUP_REFRESH_ANCHOR)
                    })
                },
                ::isNativeGroupRefreshMethod
            )
    }

    fun locateNativeGroupMarkReadMethod(context: FeatureContext): Method? {
        return loadCached(context, CACHE_NATIVE_GROUP_MARK_READ, ::isNativeGroupMarkReadMethod)
            ?: locateAndCache(
                context,
                CACHE_NATIVE_GROUP_MARK_READ,
                FindMethod().apply {
                    matcher(MethodMatcher().apply {
                        declaredClass("com.tencent.mm.storage.", StringMatchType.Contains, false)
                        usingStrings(
                            listOf("update conversation failed", NATIVE_GROUP_MARK_READ_ANCHOR)
                        )
                    })
                },
                ::isNativeGroupMarkReadMethod
            )
    }

    fun locateNativeGroupStatusNotifyMethod(context: FeatureContext): Method? {
        return loadCached(context, CACHE_NATIVE_GROUP_STATUS_NOTIFY, ::isNativeGroupStatusNotifyMethod)
            ?: locateAndCache(
                context,
                CACHE_NATIVE_GROUP_STATUS_NOTIFY,
                FindMethod().apply {
                    matcher(MethodMatcher().apply {
                        usingEqStrings(NATIVE_GROUP_STATUS_ANCHOR)
                    })
                },
                ::isNativeGroupStatusNotifyMethod
            )
    }

    fun locateNativeHideConversationMethod(context: FeatureContext): Method? {
        return loadCached(context, CACHE_NATIVE_HIDE_CONVERSATION, ::isNativeHideConversationMethod)
            ?: locateAndCache(
                context,
                CACHE_NATIVE_HIDE_CONVERSATION,
                FindMethod().apply {
                    matcher(MethodMatcher().apply {
                        usingEqStrings(NATIVE_HIDDEN_PARENT)
                    })
                },
                ::isNativeHideConversationMethod
            )
    }

    private fun loadCached(context: FeatureContext, key: String, predicate: (Method) -> Boolean): Method? {
        val prefs = DexMethodCache.prefs(context.hostContext(), CACHE_PREFS)
        val runtimeKey = DexMethodCache.runtimeKey(context.hostContext(), context.hostClassLoader())
        return DexMethodCache.load(prefs, runtimeKey, context.hostClassLoader(), key)?.takeIf(predicate)
    }

    fun locateAndCache(
        context: FeatureContext,
        key: String,
        query: FindMethod,
        predicate: (Method) -> Boolean
    ): Method? {
        val prefs = DexMethodCache.prefs(context.hostContext(), CACHE_PREFS)
        val runtimeKey = DexMethodCache.runtimeKey(context.hostContext(), context.hostClassLoader())
        val method = runCatching {
            context.dexKitBridge().findMethod(query).asSequence()
                .mapNotNull { runCatching { it.getMethodInstance(context.hostClassLoader()) }.getOrNull() }
                .firstOrNull(predicate)
        }.onFailure {
            HLog.e("$TAG 定位微信会话入口失败 key=$key: ${it.message}", it)
        }.getOrNull()
        if (method != null) {
            DexMethodCache.save(prefs, runtimeKey, key, method)
        } else {
            DexMethodCache.clear(prefs, runtimeKey, key)
        }
        return method
    }

    private fun isQueryMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return !Modifier.isAbstract(method.modifiers) &&
            Cursor::class.java.isAssignableFrom(method.returnType) &&
            types.size == 5 &&
            types[0] == Integer.TYPE &&
            List::class.java.isAssignableFrom(types[1]) &&
            types[2] == String::class.java &&
            types[3] == java.lang.Boolean.TYPE &&
            types[4] == String::class.java
    }

    private fun isShareRecentAdapterResetMethod(method: Method): Boolean {
        return !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            method.returnType == Void.TYPE && method.parameterTypes.isEmpty()
    }

    private fun isShareRecentForwardQueryMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            Cursor::class.java.isAssignableFrom(method.returnType) && types.size == 6 &&
            List::class.java.isAssignableFrom(types[0]) && types[1] == Integer.TYPE &&
            List::class.java.isAssignableFrom(types[2]) && types[3] == String::class.java &&
            types[4] == java.lang.Boolean.TYPE && types[5] == String::class.java
    }

    private fun isParentUpdateMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            method.returnType == Void.TYPE && types.size in setOf(2, 4) && types[0].isArray &&
            types[0].componentType == String::class.java && types[1] == String::class.java &&
            (types.size == 2 ||
                types[2] == java.lang.Boolean.TYPE && types[3] == java.lang.Boolean.TYPE)
    }

    private fun isNativePinnedUpdateMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            method.returnType == java.lang.Boolean.TYPE && types.size == 1 &&
            types[0] == String::class.java
    }

    private fun isNativeHideConversationMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            method.returnType == Void.TYPE && types.size == 1 &&
            types[0] == String::class.java
    }

    private fun isNativeGroupQueryMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            Cursor::class.java.isAssignableFrom(method.returnType) && types.size == 4 &&
            types[0] == Integer.TYPE && List::class.java.isAssignableFrom(types[1]) &&
            types[2] == String::class.java && types[3] == Integer.TYPE
    }

    private fun isNativeGroupMarkReadMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            method.returnType == java.lang.Boolean.TYPE && types.size == 1 &&
            types[0] == String::class.java
    }

    private fun isNativeGroupMenuCreateMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            method.returnType == Void.TYPE && types.size == 3 &&
            ContextMenu::class.java.isAssignableFrom(types[0]) &&
            View::class.java.isAssignableFrom(types[1]) &&
            types[2].name == "android.view.ContextMenu\$ContextMenuInfo" &&
            nativeGroupMenuOwner(method) != null
    }

    private fun isNativeGroupMenuClickMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            method.returnType == Void.TYPE && types.size == 2 &&
            MenuItem::class.java.isAssignableFrom(types[0]) && types[1] == Integer.TYPE
    }

    private fun nativeGroupMenuPairOwner(create: Method, click: Method): Class<*>? {
        if (!isNativeGroupMenuCreateMethod(create) || !isNativeGroupMenuClickMethod(click)) {
            return null
        }
        val owner = nativeGroupMenuOwner(create) ?: return null
        return owner.takeIf {
            KavaReflector.declaredConstructors(click.declaringClass).any { constructor ->
                owner in constructor.parameterTypes
            }
        }
    }

    private fun nativeGroupMenuOwner(create: Method): Class<*>? {
        return KavaReflector.declaredConstructors(create.declaringClass)
            .asSequence()
            .flatMap { it.parameterTypes.asSequence() }
            .distinct()
            .firstOrNull { candidate ->
                KavaReflector.declaredFields(candidate).any {
                    it.type.name == NATIVE_GROUP_FRAGMENT
                } && KavaReflector.findMethod(
                    candidate,
                    "onItemLongClick",
                    AdapterView::class.java,
                    View::class.java,
                    Integer.TYPE,
                    java.lang.Long.TYPE
                )?.let { method ->
                    method.returnType == java.lang.Boolean.TYPE &&
                        !Modifier.isAbstract(method.modifiers)
                } == true
            }
    }

    private fun isNativeGroupRefreshMethod(method: Method): Boolean {
        val types = method.parameterTypes
        if (Modifier.isStatic(method.modifiers) || Modifier.isAbstract(method.modifiers) ||
            method.returnType != Void.TYPE || types.isNotEmpty()
        ) {
            return false
        }
        return KavaReflector.declaredConstructors(method.declaringClass).any { constructor ->
            val constructorTypes = constructor.parameterTypes
            constructorTypes.size == 3 &&
                Context::class.java.isAssignableFrom(constructorTypes[0]) &&
                constructorTypes[1] == String::class.java
        }
    }

    private fun isNativeGroupStatusNotifyMethod(method: Method): Boolean {
        val types = method.parameterTypes
        return Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            method.returnType == Void.TYPE && types.size == 2 &&
            types[0] == String::class.java && types[1] == Integer.TYPE
    }

    private fun itemClickSignature(method: Method): Boolean {
        val types = method.parameterTypes
        return !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
            types.size == 4 && AdapterView::class.java.isAssignableFrom(types[0]) &&
            View::class.java.isAssignableFrom(types[1]) && types[2] == Integer.TYPE &&
            types[3] == java.lang.Long.TYPE
    }

    private fun isClickMethod(method: Method): Boolean {
        return itemClickSignature(method) && method.returnType == Void.TYPE
    }

}

internal data class NativeGroupMenuMethods(
    val create: java.lang.reflect.Method,
    val click: java.lang.reflect.Method
)
