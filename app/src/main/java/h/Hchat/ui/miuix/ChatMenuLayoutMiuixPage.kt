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
import h.Hchat.hooks.items.chatmenulayout.ChatMenuLayoutSettings
import h.Hchat.ui.FeatureSettingsProvider
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle

@Composable
internal fun ChatMenuLayoutMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val sp: SharedPreferences = remember(context) { ChatMenuLayoutSettings.preferences(context) }
    var rowsText by remember { mutableStateOf(ChatMenuLayoutSettings.rows(sp).toString()) }
    var columnsText by remember { mutableStateOf(ChatMenuLayoutSettings.columns(sp).toString()) }
    var scaleText by remember { mutableStateOf(ChatMenuLayoutSettings.scale(sp).toString()) }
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
                        key = ChatMenuLayoutSettings.KEY_ENABLE,
                        title = "自定义菜单布局",
                        summary = "关闭后恢复微信默认长按菜单布局",
                        defaultValue = ChatMenuLayoutSettings.DEFAULT_ENABLE
                    )
                }
            }
            item { SmallTitle(text = "布局") }
            item {
                SettingsCard {
                    NumberInputRow(
                        title = "菜单显示行数",
                        summary = "可见行数 " + ChatMenuLayoutSettings.MIN_ROWS + "-" + ChatMenuLayoutSettings.MAX_ROWS + "，超出后可滚动",
                        value = rowsText
                    ) { raw ->
                        val text = raw.filter { it.isDigit() }.take(1)
                        rowsText = text
                        sp.edit().putInt(
                            ChatMenuLayoutSettings.KEY_ROWS,
                            (text.toIntOrNull() ?: ChatMenuLayoutSettings.DEFAULT_ROWS)
                                .coerceIn(ChatMenuLayoutSettings.MIN_ROWS, ChatMenuLayoutSettings.MAX_ROWS)
                        ).apply()
                    }
                    NumberInputRow(
                        title = "每行功能数",
                        summary = "每行 " + ChatMenuLayoutSettings.MIN_COLUMNS + "-" + ChatMenuLayoutSettings.MAX_COLUMNS + " 个，超出可滚动",
                        value = columnsText
                    ) { raw ->
                        val text = raw.filter { it.isDigit() }.take(1)
                        columnsText = text
                        sp.edit().putInt(
                            ChatMenuLayoutSettings.KEY_COLUMNS,
                            (text.toIntOrNull() ?: ChatMenuLayoutSettings.DEFAULT_COLUMNS)
                                .coerceIn(ChatMenuLayoutSettings.MIN_COLUMNS, ChatMenuLayoutSettings.MAX_COLUMNS)
                        ).apply()
                    }
                    NumberInputRow(
                        title = "菜单整体缩放",
                        summary = "放大或缩小图标、文字和间距（百分比）",
                        value = scaleText
                    ) { raw ->
                        val text = raw.filter { it.isDigit() }.take(3)
                        scaleText = text
                        sp.edit().putInt(
                            ChatMenuLayoutSettings.KEY_SCALE,
                            (text.toIntOrNull() ?: ChatMenuLayoutSettings.DEFAULT_SCALE)
                                .coerceIn(ChatMenuLayoutSettings.MIN_SCALE, ChatMenuLayoutSettings.MAX_SCALE)
                        ).apply()
                    }
                }
            }
            item { SmallTitle(text = "恢复") }
            item {
                SettingsCard {
                    ActionRow(
                        title = "恢复微信默认",
                        summary = "恢复 3 行、每行 7 个、100% 缩放"
                    ) {
                        ChatMenuLayoutSettings.reset(sp)
                        rowsText = ChatMenuLayoutSettings.DEFAULT_ROWS.toString()
                        columnsText = ChatMenuLayoutSettings.DEFAULT_COLUMNS.toString()
                        scaleText = ChatMenuLayoutSettings.DEFAULT_SCALE.toString()
                    }
                }
            }
        }
    }
}
