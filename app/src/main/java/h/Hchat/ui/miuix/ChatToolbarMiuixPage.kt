package h.Hchat.ui.miuix

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.size
import h.Hchat.hooks.items.chattoolbar.ChatToolbarDisplayMode
import h.Hchat.hooks.items.chattoolbar.ChatToolbarFeature
import h.Hchat.hooks.items.chattoolbar.ChatToolbarRuntime
import h.Hchat.hooks.items.chattoolbar.ChatToolbarSettings
import h.Hchat.hooks.items.chattoolbar.ChatToolbarTools
import h.Hchat.ui.FeatureSettingsProvider
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ChatToolbarMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val scrollBehavior = MiuixScrollBehavior()
    val listState = rememberLazyListState()

    var enabled by remember { mutableStateOf(ChatToolbarSettings.enabled(context)) }
    var displayMode by remember { mutableStateOf(ChatToolbarSettings.displayMode(context)) }
    val order = remember { mutableStateListOf<String>().apply { addAll(ChatToolbarSettings.order(context)) } }
    val enabledIds = remember {
        mutableStateListOf<String>().apply { addAll(ChatToolbarSettings.enabledIds(context)) }
    }
    var modeMenuVisible by remember { mutableStateOf(false) }

    fun resetDraft() {
        order.clear()
        order.addAll(ChatToolbarTools.all.map { it.id })
        enabledIds.clear()
        enabledIds.addAll(ChatToolbarTools.defaultEnabledIds)
        displayMode = ChatToolbarDisplayMode.ICON_AND_TEXT
        enabled = false
    }

    fun save() {
        val ok = ChatToolbarSettings.save(context, enabled, displayMode, order, enabledIds.toSet())
        if (ok) {
            ChatToolbarRuntime.notifySettingsChanged(context)
            toast(context, "聊天工具栏已保存")
        } else {
            toast(context, "保存失败，请重试")
        }
    }

    PageScaffold(
        title = provider.title(),
        largeTitle = provider.title(),
        scrollBehavior = scrollBehavior,
        onBack = onBack,
        bottomBar = {
            BottomActionBar(
                primaryText = "保存",
                onPrimaryClick = ::save,
                secondaryText = "取消",
                onSecondaryClick = onBack,
                middleText = "重置",
                onMiddleClick = ::resetDraft
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            state = listState,
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 84.dp
            )
        ) {
            item { SmallTitle(text = "聊天输入区") }
            item {
                SettingsCard {
                    SwitchRow(
                        checked = enabled,
                        title = "聊天工具栏",
                        summary = "在输入框上方显示当前会话可用的微信工具",
                        onCheckedChange = { enabled = it }
                    )
                    ValueRow(
                        title = "显示方式",
                        value = displayMode.label,
                        onClick = { modeMenuVisible = !modeMenuVisible }
                    )
                    if (modeMenuVisible) {
                        ChatToolbarDisplayMode.entries.forEach { mode ->
                            ChoiceRow(
                                text = mode.label,
                                selected = mode == displayMode,
                                onClick = {
                                    displayMode = mode
                                    modeMenuVisible = false
                                }
                            )
                        }
                    }
                    InfoRow(title = "工具来源", value = "按当前聊天的微信原生“+”面板动态显示")
                }
            }
            item { SmallTitle(text = "工具与顺序") }
            item {
                SettingsCard {
                    order.forEachIndexed { index, id ->
                        val tool = ChatToolbarTools.byId(id) ?: return@forEachIndexed
                        ToolOrderRow(
                            label = tool.label,
                            summary = tool.summary,
                            enabled = id in enabledIds,
                            canMoveUp = index > 0,
                            canMoveDown = index < order.lastIndex,
                            onMoveUp = {
                                if (index > 0) {
                                    val item = order.removeAt(index)
                                    order.add(index - 1, item)
                                }
                            },
                            onMoveDown = {
                                if (index < order.lastIndex) {
                                    val item = order.removeAt(index)
                                    order.add(index + 1, item)
                                }
                            },
                            onEnabledChange = { checked ->
                                if (checked) {
                                    if (id !in enabledIds) enabledIds.add(id)
                                } else {
                                    enabledIds.remove(id)
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolOrderRow(
    label: String,
    summary: String,
    enabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEnabledChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, color = MiuixTheme.colorScheme.onSurface)
            Text(
                text = summary,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 11.sp
            )
        }
        Text(
            text = "⌃",
            modifier = Modifier.size(30.dp).clickable(enabled = canMoveUp, onClick = onMoveUp),
            color = if (canMoveUp) MiuixTheme.colorScheme.onSurfaceVariantSummary
            else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.3f)
        )
        Text(
            text = "⌄",
            modifier = Modifier.size(30.dp).clickable(enabled = canMoveDown, onClick = onMoveDown),
            color = if (canMoveDown) MiuixTheme.colorScheme.onSurfaceVariantSummary
            else MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.3f)
        )
        Switch(checked = enabled, onCheckedChange = onEnabledChange)
    }
}

@Composable
private fun ValueRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = title, color = MiuixTheme.colorScheme.onSurface)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = value, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            Text(
                text = "›",
                modifier = Modifier.padding(start = 6.dp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
    }
}

@Composable
private fun ChoiceRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(start = 32.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            color = MiuixTheme.colorScheme.onSurface
        )
        if (selected) Text(text = "✓", color = MiuixTheme.colorScheme.onSurface)
    }
}

@Composable
private fun InfoRow(title: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, color = MiuixTheme.colorScheme.onSurface)
        Text(
            text = value,
            modifier = Modifier.padding(start = 12.dp).weight(1f),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 12.sp
        )
    }
}

private fun toast(context: Context, message: String) {
    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
}
