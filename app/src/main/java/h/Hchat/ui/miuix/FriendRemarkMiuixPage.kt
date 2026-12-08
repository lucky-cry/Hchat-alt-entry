package h.Hchat.ui.miuix

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import h.Hchat.hooks.items.friendremark.FriendRemarkSettings
import h.Hchat.ui.FeatureSettingsProvider
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle

@Composable
internal fun FriendRemarkMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val sp: SharedPreferences = remember(context) { FriendRemarkSettings.preferences(context) }
    var template by remember { mutableStateOf(FriendRemarkSettings.template(sp)) }
    var waitText by remember { mutableStateOf(FriendRemarkSettings.waitSeconds(sp).toString()) }
    val scrollBehavior = MiuixScrollBehavior()
    PageScaffold(
        title = provider.title(),
        largeTitle = provider.title(),
        scrollBehavior = scrollBehavior,
        onBack = onBack
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp
            )
        ) {
            item { SmallTitle(text = "开关") }
            item {
                SettingsCard {
                    SwitchRow(
                        sp = sp,
                        key = FriendRemarkSettings.KEY_ENABLE,
                        title = "新好友自动备注",
                        summary = "通过好友申请后自动写入备注，含手动同意与自动通过",
                        defaultValue = FriendRemarkSettings.DEFAULT_ENABLE
                    )
                }
            }
            item { SmallTitle(text = "备注模板") }
            item {
                SettingsCard {
                    InputRow(
                        title = "备注内容",
                        summary = "支持 {nickname} {wxid} {alias} {date} {date:yyMMdd}",
                        value = template
                    ) { value ->
                        template = value
                        sp.edit().putString(FriendRemarkSettings.KEY_TEMPLATE, value).apply()
                    }
                }
            }
            item { SmallTitle(text = "策略") }
            item {
                SettingsCard {
                    SwitchRow(
                        sp = sp,
                        key = FriendRemarkSettings.KEY_ONLY_IF_EMPTY,
                        title = "仅当备注为空时写入",
                        summary = "关闭后覆盖已有备注",
                        defaultValue = FriendRemarkSettings.DEFAULT_ONLY_IF_EMPTY
                    )
                    NumberInputRow(
                        title = "等待联系人就绪",
                        summary = "通过后等待联系人在库，最多 " + FriendRemarkSettings.MIN_WAIT_SECONDS + "-" + FriendRemarkSettings.MAX_WAIT_SECONDS + " 秒",
                        value = waitText
                    ) { raw ->
                        val text = raw.filter { it.isDigit() }.take(2)
                        waitText = text
                        sp.edit().putInt(
                            FriendRemarkSettings.KEY_WAIT_SECONDS,
                            (text.toIntOrNull() ?: FriendRemarkSettings.DEFAULT_WAIT_SECONDS)
                                .coerceIn(FriendRemarkSettings.MIN_WAIT_SECONDS, FriendRemarkSettings.MAX_WAIT_SECONDS)
                        ).apply()
                    }
                }
            }
            item { SmallTitle(text = "恢复") }
            item {
                SettingsCard {
                    ActionRow(
                        title = "恢复默认",
                        summary = "恢复默认模板与策略"
                    ) {
                        FriendRemarkSettings.reset(sp)
                        template = FriendRemarkSettings.DEFAULT_TEMPLATE
                        waitText = FriendRemarkSettings.DEFAULT_WAIT_SECONDS.toString()
                    }
                }
            }
        }
    }
}
