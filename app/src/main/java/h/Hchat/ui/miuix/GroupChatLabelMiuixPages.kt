package h.Hchat.ui.miuix

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import h.Hchat.hooks.items.grouplabel.GroupChatLabel
import h.Hchat.hooks.items.grouplabel.GroupChatLabelStore
import h.Hchat.ui.FeatureSettingsProvider
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle

@Composable
internal fun GroupChatLabelMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    var labels by remember { mutableStateOf(GroupChatLabelStore.load(context)) }
    var route by remember { mutableStateOf<GroupChatLabelRoute>(GroupChatLabelRoute.Main) }

    fun saveLabels(next: List<GroupChatLabel>) {
        labels = next
        GroupChatLabelStore.save(context, next)
    }

    SettingsRouteTransition(
        targetState = route,
        label = "GroupChatLabelRoute",
        depthOf = {
            when (it) {
                GroupChatLabelRoute.Main -> 0
                is GroupChatLabelRoute.Editor -> 1
                is GroupChatLabelRoute.GroupPicker -> 2
            }
        }
    ) { currentRoute ->
        when (currentRoute) {
            GroupChatLabelRoute.Main -> GroupChatLabelListPage(
                title = provider.title(),
                labels = labels,
                onBack = onBack,
                onAdd = { route = GroupChatLabelRoute.Editor(GroupChatLabelStore.newLabel(), false) },
                onOpen = { route = GroupChatLabelRoute.Editor(it, true) }
            )
            is GroupChatLabelRoute.Editor -> GroupChatLabelEditorPage(
                context = context,
                label = currentRoute.label,
                existing = currentRoute.existing,
                onBack = { route = GroupChatLabelRoute.Main },
                onPickGroups = { draft ->
                    route = GroupChatLabelRoute.GroupPicker(draft, currentRoute.existing)
                },
                onSave = { draft ->
                    if (labels.any { it.id != draft.id && it.name.equals(draft.name, ignoreCase = true) }) {
                        Toast.makeText(context, "标签名称已存在", Toast.LENGTH_SHORT).show()
                    } else {
                        val next = if (currentRoute.existing) {
                            labels.map { if (it.id == draft.id) draft else it }
                        } else {
                            labels + draft
                        }
                        saveLabels(next)
                        Toast.makeText(context, "群聊标签已保存", Toast.LENGTH_SHORT).show()
                        route = GroupChatLabelRoute.Main
                    }
                },
                onDelete = {
                    saveLabels(labels.filterNot { it.id == currentRoute.label.id })
                    Toast.makeText(context, "群聊标签已删除", Toast.LENGTH_SHORT).show()
                    route = GroupChatLabelRoute.Main
                }
            )
            is GroupChatLabelRoute.GroupPicker -> ContactPickerPage(
                context = context,
                request = ContactPickerRequest(
                    title = "选择标签群聊",
                    mode = ContactPickerMode.GROUPS,
                    multiSelect = true,
                    existingValue = formatIds(currentRoute.label.groupIds),
                    onValue = {},
                    enableGroupLabels = false
                ),
                onBack = {
                    route = GroupChatLabelRoute.Editor(currentRoute.label, currentRoute.existing)
                },
                onConfirm = { selected ->
                    route = GroupChatLabelRoute.Editor(
                        currentRoute.label.copy(groupIds = selected.map { it.id }.toSet()),
                        currentRoute.existing
                    )
                }
            )
        }
    }
}

@Composable
internal fun GroupChatLabelListPage(
    title: String,
    labels: List<GroupChatLabel>,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onOpen: (GroupChatLabel) -> Unit
) {
    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()
    PageScaffold(
        title = title,
        largeTitle = title,
        scrollBehavior = scrollBehavior,
        bottomBar = {
            BottomActionBar(
                primaryText = "新增标签",
                onPrimaryClick = onAdd,
                secondaryText = "返回",
                onSecondaryClick = onBack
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
            item { SmallTitle(text = "分类标签") }
            item {
                SettingsCard {
                    if (labels.isEmpty()) {
                        EmptyText("暂无群聊标签")
                    } else {
                        labels.forEachIndexed { index, label ->
                            SelectRow(
                                title = label.name,
                                summary = "${label.groupIds.size} 个群聊",
                                onClick = { onOpen(label) }
                            )
                            if (index < labels.lastIndex) InsetDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun GroupChatLabelEditorPage(
    context: Context,
    label: GroupChatLabel,
    existing: Boolean,
    onBack: () -> Unit,
    onPickGroups: (GroupChatLabel) -> Unit,
    onSave: (GroupChatLabel) -> Unit,
    onDelete: () -> Unit
) {
    var name by remember(label) { mutableStateOf(label.name) }
    val groupIds = label.groupIds
    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()
    val draft = label.copy(name = name.trim(), groupIds = groupIds)
    PageScaffold(
        title = if (existing) "编辑群聊标签" else "新增群聊标签",
        largeTitle = if (existing) "编辑群聊标签" else "新增群聊标签",
        scrollBehavior = scrollBehavior,
        bottomBar = {
            BottomActionBar(
                primaryText = "保存标签",
                onPrimaryClick = {
                    if (draft.name.isBlank()) {
                        Toast.makeText(context, "请输入标签名称", Toast.LENGTH_SHORT).show()
                    } else {
                        onSave(draft)
                    }
                },
                secondaryText = "返回",
                onSecondaryClick = onBack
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
            item { SmallTitle(text = "标签") }
            item {
                SettingsCard {
                    InputRow("标签名称", "用于任务和名单选择器", name) { name = it }
                    InsetDivider()
                    ActionRow(
                        title = "标签群聊",
                        summary = if (groupIds.isEmpty()) "未选择群聊" else "已选择 ${groupIds.size} 个群聊"
                    ) {
                        onPickGroups(draft)
                    }
                }
            }
            if (existing) {
                item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "操作") }
                item {
                    SettingsCard {
                        ActionRow("删除标签", "删除后不会移除原功能中已经保存的群聊", onDelete)
                    }
                }
            }
        }
    }
}
