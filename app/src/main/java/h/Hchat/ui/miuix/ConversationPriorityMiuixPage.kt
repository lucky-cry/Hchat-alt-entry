package h.Hchat.ui.miuix

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import h.Hchat.hooks.items.conversationgroup.ConversationGroupHomeProjection
import h.Hchat.hooks.items.conversationgroup.ConversationGroupRuntime
import h.Hchat.hooks.items.conversationpriority.ConversationPriorityStore
import h.Hchat.preferences.HchatStorage
import h.Hchat.ui.FeatureSettingsProvider
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle

@Composable
internal fun ConversationPriorityMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val sp = remember {
        HchatStorage.preferences(context, ConversationPriorityStore.PREFS_NAME)
    }
    var enabled by remember {
        mutableStateOf(sp.getBoolean(
            ConversationPriorityStore.KEY_ENABLE,
            ConversationPriorityStore.DEFAULT_ENABLE
        ))
    }
    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()

    PageScaffold(
        title = provider.title(),
        largeTitle = provider.title(),
        scrollBehavior = scrollBehavior,
        bottomBar = { BottomActionBar("返回", onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 84.dp
            )
        ) {
            item { SmallTitle(text = "功能开关") }
            item {
                SettingsCard {
                    SwitchRow(
                        checked = enabled,
                        title = "长按会话设置优先级",
                        summary = "开启后长按首页聊天会出现“设置优先级”；关闭后不显示该菜单，也不应用优先级排序",
                        onCheckedChange = { checked ->
                            enabled = checked
                            sp.edit().putBoolean(ConversationPriorityStore.KEY_ENABLE, checked).apply()
                            val reloaded = runCatching {
                                ConversationGroupRuntime.reloadConversationList()
                            }.getOrDefault(false)
                            if (!reloaded) ConversationGroupHomeProjection.refresh()
                        }
                    )
                }
            }
        }
    }
}
