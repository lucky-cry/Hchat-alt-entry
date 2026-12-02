package h.Hchat.ui.miuix

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.ui.unit.sp
import h.Hchat.hooks.items.groupleave.GroupLeaveMonitorSettings
import h.Hchat.hooks.items.membertitle.MemberTitleStore
import h.Hchat.hooks.items.payment.core.RedPacketRuleConfig
import h.Hchat.preferences.HchatStorage
import h.Hchat.ui.FeatureSettingsProvider
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle

@Composable
internal fun GroupLeaveMonitorMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val sp = remember { HchatStorage.preferences(context, GroupLeaveMonitorSettings.PREFS_NAME) }
    var groupPicker by remember { mutableStateOf<ContactPickerRequest?>(null) }
    var favoritePicker by remember { mutableStateOf<FavoritePickerRequest?>(null) }
    var showGroupManager by remember { mutableStateOf(false) }
    var showTemplateManager by remember { mutableStateOf(false) }
    var showBatchTemplateBinding by remember { mutableStateOf(false) }
    var groupEditor by remember { mutableStateOf<Pair<String, String>?>(null) }
    var templateEditor by remember { mutableStateOf<GroupLeaveTemplateEditorRequest?>(null) }
    var replyTemplates by remember {
        mutableStateOf(GroupLeaveMonitorSettings.parseTemplates(sp.getString(GroupLeaveMonitorSettings.KEY_REPLY_TEMPLATES, "").orEmpty()))
    }
    var replyTemplateBindings by remember {
        mutableStateOf(GroupLeaveMonitorSettings.parseBindings(sp.getString(GroupLeaveMonitorSettings.KEY_REPLY_TEMPLATE_BINDINGS, "").orEmpty()))
    }
    var leaveNoticeEnabled by remember {
        mutableStateOf(sp.getBoolean(GroupLeaveMonitorSettings.KEY_ENABLE, GroupLeaveMonitorSettings.DEFAULT_ENABLE))
    }
    var leaveNoticeText by remember {
        mutableStateOf(
            sp.getString(
                GroupLeaveMonitorSettings.KEY_LEAVE_NOTICE_TEXT,
                GroupLeaveMonitorSettings.DEFAULT_LEAVE_NOTICE_TEXT
            ) ?: GroupLeaveMonitorSettings.DEFAULT_LEAVE_NOTICE_TEXT
        )
    }
    var inviteNoticeEnabled by remember {
        mutableStateOf(
            sp.getBoolean(
                GroupLeaveMonitorSettings.KEY_INVITE_DETAIL_ENABLE,
                GroupLeaveMonitorSettings.DEFAULT_INVITE_DETAIL_ENABLE
            )
        )
    }
    var inviteNoticeText by remember {
        mutableStateOf(
            sp.getString(
                GroupLeaveMonitorSettings.KEY_INVITE_NOTICE_TEXT,
                GroupLeaveMonitorSettings.DEFAULT_INVITE_NOTICE_TEXT
            ) ?: GroupLeaveMonitorSettings.DEFAULT_INVITE_NOTICE_TEXT
        )
    }
    var noticeScope by remember {
        mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_NOTICE_SCOPE, GroupLeaveMonitorSettings.DEFAULT_NOTICE_SCOPE) ?: GroupLeaveMonitorSettings.DEFAULT_NOTICE_SCOPE)
    }
    var noticeGroups by remember { mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_NOTICE_GROUPS, "").orEmpty()) }
    var wxidColor by remember {
        mutableStateOf(
            MemberTitleStore.cleanColor(
                sp.getString(
                    GroupLeaveMonitorSettings.KEY_WXID_COLOR,
                    GroupLeaveMonitorSettings.DEFAULT_WXID_COLOR
                )?.substringBefore(',')
            ).ifEmpty { GroupLeaveMonitorSettings.DEFAULT_WXID_COLOR }
        )
    }
    var listenGroups by remember {
        mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_LISTEN_GROUPS, "").orEmpty())
    }
    var promptType by remember {
        mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_PROMPT_TYPE, GroupLeaveMonitorSettings.DEFAULT_PROMPT_TYPE) ?: GroupLeaveMonitorSettings.DEFAULT_PROMPT_TYPE)
    }
    var bothOrder by remember {
        mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_BOTH_ORDER, GroupLeaveMonitorSettings.DEFAULT_BOTH_ORDER) ?: GroupLeaveMonitorSettings.DEFAULT_BOTH_ORDER)
    }
    var delaySeconds by remember {
        mutableStateOf(sp.getInt(GroupLeaveMonitorSettings.KEY_DELAY_SECONDS, GroupLeaveMonitorSettings.DEFAULT_DELAY_SECONDS).toString())
    }
    var joinText by remember {
        mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_JOIN_TEXT, GroupLeaveMonitorSettings.DEFAULT_JOIN_TEXT) ?: GroupLeaveMonitorSettings.DEFAULT_JOIN_TEXT)
    }
    var leftText by remember {
        mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_LEFT_TEXT, GroupLeaveMonitorSettings.DEFAULT_LEFT_TEXT) ?: GroupLeaveMonitorSettings.DEFAULT_LEFT_TEXT)
    }
    var joinCardTitle by remember {
        mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_JOIN_CARD_TITLE, GroupLeaveMonitorSettings.DEFAULT_JOIN_CARD_TITLE) ?: GroupLeaveMonitorSettings.DEFAULT_JOIN_CARD_TITLE)
    }
    var joinCardDesc by remember {
        mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_JOIN_CARD_DESC, GroupLeaveMonitorSettings.DEFAULT_JOIN_CARD_DESC) ?: GroupLeaveMonitorSettings.DEFAULT_JOIN_CARD_DESC)
    }
    var leftCardTitle by remember {
        mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_LEFT_CARD_TITLE, GroupLeaveMonitorSettings.DEFAULT_LEFT_CARD_TITLE) ?: GroupLeaveMonitorSettings.DEFAULT_LEFT_CARD_TITLE)
    }
    var leftCardDesc by remember {
        mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_LEFT_CARD_DESC, GroupLeaveMonitorSettings.DEFAULT_LEFT_CARD_DESC) ?: GroupLeaveMonitorSettings.DEFAULT_LEFT_CARD_DESC)
    }
    var mediaOrder by remember {
        mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_MEDIA_ORDER, GroupLeaveMonitorSettings.DEFAULT_MEDIA_ORDER) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_ORDER)
    }
    var mediaSequence by remember {
        mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_MEDIA_SEQUENCE, GroupLeaveMonitorSettings.DEFAULT_MEDIA_SEQUENCE) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_SEQUENCE)
    }
    var joinImages by remember { mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_JOIN_IMAGE_PATHS, "").orEmpty()) }
    var leftImages by remember { mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_LEFT_IMAGE_PATHS, "").orEmpty()) }
    var joinVoices by remember { mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_JOIN_VOICE_PATHS, "").orEmpty()) }
    var leftVoices by remember { mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_LEFT_VOICE_PATHS, "").orEmpty()) }
    var joinEmojis by remember { mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_JOIN_EMOJI_PATHS, "").orEmpty()) }
    var leftEmojis by remember { mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_LEFT_EMOJI_PATHS, "").orEmpty()) }
    var joinVideos by remember { mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_JOIN_VIDEO_PATHS, "").orEmpty()) }
    var leftVideos by remember { mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_LEFT_VIDEO_PATHS, "").orEmpty()) }
    var joinFiles by remember { mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_JOIN_FILE_PATHS, "").orEmpty()) }
    var leftFiles by remember { mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_LEFT_FILE_PATHS, "").orEmpty()) }
    var joinFavorites by remember { mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_JOIN_FAVORITE_PATHS, "").orEmpty()) }
    var leftFavorites by remember { mutableStateOf(sp.getString(GroupLeaveMonitorSettings.KEY_LEFT_FAVORITE_PATHS, "").orEmpty()) }
    var promptDelay by remember { mutableStateOf(sp.getInt(GroupLeaveMonitorSettings.KEY_PROMPT_DELAY_MS, GroupLeaveMonitorSettings.DEFAULT_PROMPT_DELAY_MS).toString()) }
    var imageDelay by remember { mutableStateOf(sp.getInt(GroupLeaveMonitorSettings.KEY_IMAGE_DELAY_MS, GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS).toString()) }
    var voiceDelay by remember { mutableStateOf(sp.getInt(GroupLeaveMonitorSettings.KEY_VOICE_DELAY_MS, GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS).toString()) }
    var emojiDelay by remember { mutableStateOf(sp.getInt(GroupLeaveMonitorSettings.KEY_EMOJI_DELAY_MS, GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS).toString()) }
    var videoDelay by remember { mutableStateOf(sp.getInt(GroupLeaveMonitorSettings.KEY_VIDEO_DELAY_MS, GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS).toString()) }
    var fileDelay by remember { mutableStateOf(sp.getInt(GroupLeaveMonitorSettings.KEY_FILE_DELAY_MS, GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS).toString()) }
    var favoriteDelay by remember { mutableStateOf(sp.getInt(GroupLeaveMonitorSettings.KEY_FAVORITE_DELAY_MS, GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS).toString()) }
    val listState = rememberLazyListState()
    val groupEditorListStates = remember { mutableMapOf<String, LazyListState>() }
    val scrollBehavior = MiuixScrollBehavior()

    val route = when {
        templateEditor != null -> GroupLeaveRoute.TemplateEditor(templateEditor!!)
        groupEditor != null -> GroupLeaveRoute.GroupEditor(groupEditor!!.first, groupEditor!!.second)
        showBatchTemplateBinding -> GroupLeaveRoute.BatchTemplateBinding
        showTemplateManager -> GroupLeaveRoute.TemplateManager
        favoritePicker != null -> GroupLeaveRoute.FavoritePicker(favoritePicker!!)
        groupPicker != null -> GroupLeaveRoute.ContactPicker(groupPicker!!)
        showGroupManager -> GroupLeaveRoute.GroupManager
        else -> GroupLeaveRoute.Main
    }

    SettingsRouteTransition(
        targetState = route,
        label = "GroupLeaveRouteTransition",
        depthOf = { it.depth() }
    ) { currentRoute ->
        when (currentRoute) {
            is GroupLeaveRoute.ContactPicker -> {
                val request = currentRoute.request
                ContactPickerPage(
                    context = context,
                    request = request,
                    onBack = { groupPicker = null },
                    onConfirm = { selected ->
                        request.onValue(formatIds(selected.map { it.id }))
                        groupPicker = null
                    }
                )
            }
            is GroupLeaveRoute.FavoritePicker -> {
                FavoritePickerPage(
                    request = currentRoute.request,
                    onBack = { favoritePicker = null }
                )
            }
            GroupLeaveRoute.GroupManager -> {
                GroupMemberGroupManagerPage(
                    context = context,
                    listenGroups = listenGroups,
                    templates = replyTemplates,
                    templateBindings = replyTemplateBindings,
                    onBack = { showGroupManager = false },
                    onOpenTemplates = { showTemplateManager = true },
                    onBatchApplyTemplate = { showBatchTemplateBinding = true },
                    onDeleteGroups = { targets ->
                        val targetIds = targets.mapTo(HashSet()) { it.id }
                        val nextListenGroups = formatIds(parseIds(listenGroups) - targetIds)
                        val nextBindings = replyTemplateBindings.filterNot { it.groupId in targetIds }
                        targetIds.forEach { groupId ->
                            deleteGroupMemberConfiguration(sp, groupId, nextListenGroups, nextBindings)
                            groupEditorListStates.remove(groupId)
                        }
                        listenGroups = nextListenGroups
                        replyTemplateBindings = nextBindings
                        Toast.makeText(context, "已删除 ${targets.size} 个监听群", Toast.LENGTH_SHORT).show()
                    },
                    onPickGroups = {
                        groupPicker = ContactPickerRequest(
                            title = "选择监听群",
                            mode = ContactPickerMode.GROUPS,
                            multiSelect = true,
                            existingValue = listenGroups,
                            onValue = { next ->
                                listenGroups = next
                                sp.edit().putString(GroupLeaveMonitorSettings.KEY_LISTEN_GROUPS, next).apply()
                            }
                        )
                    },
                    onOpenGroup = { id, label -> groupEditor = id to label }
                )
            }
            is GroupLeaveRoute.GroupEditor -> {
                GroupMemberGroupEditorPage(
                    context = context,
                    sp = sp,
                    groupId = currentRoute.groupId,
                    groupLabel = currentRoute.label,
                    templates = replyTemplates,
                    templateBindings = replyTemplateBindings,
                    listState = groupEditorListStates.getOrPut(currentRoute.groupId) { LazyListState() },
                    onTemplateBindingsChanged = { next ->
                        replyTemplateBindings = next
                        sp.edit()
                            .putString(GroupLeaveMonitorSettings.KEY_REPLY_TEMPLATE_BINDINGS, GroupLeaveMonitorSettings.encodeBindings(next))
                            .apply()
                    },
                    onDelete = {
                        val nextListenGroups = formatIds(parseIds(listenGroups) - currentRoute.groupId)
                        val nextBindings = replyTemplateBindings.filterNot { it.groupId == currentRoute.groupId }
                        deleteGroupMemberConfiguration(
                            sp,
                            currentRoute.groupId,
                            nextListenGroups,
                            nextBindings
                        )
                        listenGroups = nextListenGroups
                        replyTemplateBindings = nextBindings
                        groupEditorListStates.remove(currentRoute.groupId)
                        Toast.makeText(context, "群配置已删除", Toast.LENGTH_SHORT).show()
                        groupEditor = null
                    },
                    onBack = { groupEditor = null }
                )
            }
            GroupLeaveRoute.TemplateManager -> {
                GroupLeaveTemplateListPage(
                    templates = replyTemplates,
                    bindings = replyTemplateBindings,
                    onBack = { showTemplateManager = false },
                    onOpenTemplate = { index, template ->
                        templateEditor = GroupLeaveTemplateEditorRequest(index, template, canDelete = true)
                    },
                    onAddTemplate = {
                        templateEditor = GroupLeaveTemplateEditorRequest(
                            replyTemplates.size,
                            newGroupLeaveTemplate(replyTemplates.size + 1, sp),
                            canDelete = false
                        )
                    }
                )
            }
            GroupLeaveRoute.BatchTemplateBinding -> {
                GroupLeaveBatchTemplateBindingPage(
                    context = context,
                    listenGroups = listenGroups,
                    templates = replyTemplates,
                    bindings = replyTemplateBindings,
                    onBack = { showBatchTemplateBinding = false },
                    onSave = { additions ->
                        val next = upsertGroupLeaveTemplateBindings(replyTemplateBindings, additions)
                        replyTemplateBindings = next
                        sp.edit()
                            .putString(GroupLeaveMonitorSettings.KEY_REPLY_TEMPLATE_BINDINGS, GroupLeaveMonitorSettings.encodeBindings(next))
                            .apply()
                        Toast.makeText(context, "模板已套用到 ${additions.size} 个群", Toast.LENGTH_SHORT).show()
                        showBatchTemplateBinding = false
                    }
                )
            }
            is GroupLeaveRoute.TemplateEditor -> {
                val request = currentRoute.request
                GroupLeaveTemplateEditorPage(
                    context = context,
                    request = request,
                    onBack = { templateEditor = null },
                    onSave = { updated ->
                        val next = if (request.index in replyTemplates.indices) {
                            replyTemplates.toMutableList().also { it[request.index] = updated }
                        } else {
                            replyTemplates + updated
                        }
                        replyTemplates = next
                        sp.edit()
                            .putString(GroupLeaveMonitorSettings.KEY_REPLY_TEMPLATES, GroupLeaveMonitorSettings.encodeTemplates(next))
                            .apply()
                        Toast.makeText(context, "模板已保存", Toast.LENGTH_SHORT).show()
                        templateEditor = null
                    },
                    onDelete = {
                        if (request.index in replyTemplates.indices) {
                            val deletedId = replyTemplates[request.index].id
                            val nextTemplates = replyTemplates.toMutableList().also { it.removeAt(request.index) }
                            val nextBindings = replyTemplateBindings.filterNot { it.templateId == deletedId }
                            replyTemplates = nextTemplates
                            replyTemplateBindings = nextBindings
                            sp.edit()
                                .putString(GroupLeaveMonitorSettings.KEY_REPLY_TEMPLATES, GroupLeaveMonitorSettings.encodeTemplates(nextTemplates))
                                .putString(GroupLeaveMonitorSettings.KEY_REPLY_TEMPLATE_BINDINGS, GroupLeaveMonitorSettings.encodeBindings(nextBindings))
                                .apply()
                            Toast.makeText(context, "模板已删除", Toast.LENGTH_SHORT).show()
                        }
                        templateEditor = null
                    }
                )
            }
            GroupLeaveRoute.Main -> PageScaffold(
        title = provider.title(),
        largeTitle = provider.title(),
        scrollBehavior = scrollBehavior,
        bottomBar = {
            BottomActionBar(
                primaryText = "保存设置",
                onPrimaryClick = {
                    val cleaned = MemberTitleStore.cleanColor(wxidColor.substringBefore(','))
                        .ifEmpty { GroupLeaveMonitorSettings.DEFAULT_WXID_COLOR }
                    wxidColor = cleaned
                    sp.edit()
                        .putBoolean(GroupLeaveMonitorSettings.KEY_ENABLE, leaveNoticeEnabled)
                        .putString(GroupLeaveMonitorSettings.KEY_LEAVE_NOTICE_TEXT, leaveNoticeText)
                        .putBoolean(GroupLeaveMonitorSettings.KEY_INVITE_DETAIL_ENABLE, inviteNoticeEnabled)
                        .putString(GroupLeaveMonitorSettings.KEY_INVITE_NOTICE_TEXT, inviteNoticeText)
                        .putString(GroupLeaveMonitorSettings.KEY_NOTICE_SCOPE, noticeScope)
                        .putString(GroupLeaveMonitorSettings.KEY_NOTICE_GROUPS, noticeGroups)
                        .putString(GroupLeaveMonitorSettings.KEY_WXID_COLOR, cleaned)
                        .putString(GroupLeaveMonitorSettings.KEY_LISTEN_GROUPS, listenGroups)
                        .putInt(GroupLeaveMonitorSettings.KEY_DELAY_SECONDS, delaySeconds.toIntOrNull()?.coerceIn(0, 600) ?: GroupLeaveMonitorSettings.DEFAULT_DELAY_SECONDS)
                        .putString(GroupLeaveMonitorSettings.KEY_PROMPT_TYPE, promptType)
                        .putString(GroupLeaveMonitorSettings.KEY_BOTH_ORDER, bothOrder)
                        .putString(GroupLeaveMonitorSettings.KEY_JOIN_TEXT, joinText)
                        .putString(GroupLeaveMonitorSettings.KEY_LEFT_TEXT, leftText)
                        .putString(GroupLeaveMonitorSettings.KEY_JOIN_CARD_TITLE, joinCardTitle)
                        .putString(GroupLeaveMonitorSettings.KEY_JOIN_CARD_DESC, joinCardDesc)
                        .putString(GroupLeaveMonitorSettings.KEY_LEFT_CARD_TITLE, leftCardTitle)
                        .putString(GroupLeaveMonitorSettings.KEY_LEFT_CARD_DESC, leftCardDesc)
                        .putString(GroupLeaveMonitorSettings.KEY_MEDIA_ORDER, mediaOrder)
                        .putString(GroupLeaveMonitorSettings.KEY_MEDIA_SEQUENCE, mediaSequence)
                        .putString(GroupLeaveMonitorSettings.KEY_JOIN_IMAGE_PATHS, joinImages)
                        .putString(GroupLeaveMonitorSettings.KEY_LEFT_IMAGE_PATHS, leftImages)
                        .putString(GroupLeaveMonitorSettings.KEY_JOIN_VOICE_PATHS, joinVoices)
                        .putString(GroupLeaveMonitorSettings.KEY_LEFT_VOICE_PATHS, leftVoices)
                        .putString(GroupLeaveMonitorSettings.KEY_JOIN_EMOJI_PATHS, joinEmojis)
                        .putString(GroupLeaveMonitorSettings.KEY_LEFT_EMOJI_PATHS, leftEmojis)
                        .putString(GroupLeaveMonitorSettings.KEY_JOIN_VIDEO_PATHS, joinVideos)
                        .putString(GroupLeaveMonitorSettings.KEY_LEFT_VIDEO_PATHS, leftVideos)
                        .putString(GroupLeaveMonitorSettings.KEY_JOIN_FILE_PATHS, joinFiles)
                        .putString(GroupLeaveMonitorSettings.KEY_LEFT_FILE_PATHS, leftFiles)
                        .putString(GroupLeaveMonitorSettings.KEY_JOIN_FAVORITE_PATHS, joinFavorites)
                        .putString(GroupLeaveMonitorSettings.KEY_LEFT_FAVORITE_PATHS, leftFavorites)
                        .putInt(GroupLeaveMonitorSettings.KEY_PROMPT_DELAY_MS, promptDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_PROMPT_DELAY_MS)
                        .putInt(GroupLeaveMonitorSettings.KEY_IMAGE_DELAY_MS, imageDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)
                        .putInt(GroupLeaveMonitorSettings.KEY_VOICE_DELAY_MS, voiceDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)
                        .putInt(GroupLeaveMonitorSettings.KEY_EMOJI_DELAY_MS, emojiDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)
                        .putInt(GroupLeaveMonitorSettings.KEY_VIDEO_DELAY_MS, videoDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)
                        .putInt(GroupLeaveMonitorSettings.KEY_FILE_DELAY_MS, fileDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)
                        .putInt(GroupLeaveMonitorSettings.KEY_FAVORITE_DELAY_MS, favoriteDelay.toIntOrNull()?.coerceAtLeast(0) ?: GroupLeaveMonitorSettings.DEFAULT_MEDIA_DELAY_MS)
                        .apply()
                    Toast.makeText(context, "设置已保存", Toast.LENGTH_SHORT).show()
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
            item { SmallTitle(text = "系统消息") }
            item {
                SettingsCard {
                    SwitchRow(
                        leaveNoticeEnabled,
                        "退群系统消息",
                        "保留现有退群监控逻辑，检测到成员退出后插入可点击资料页的系统消息",
                        onCheckedChange = {
                            leaveNoticeEnabled = it
                            sp.edit().putBoolean(GroupLeaveMonitorSettings.KEY_ENABLE, it).apply()
                        }
                    )
                    if (leaveNoticeEnabled) {
                        InsetDivider()
                        VariableInputRow(
                            "退群系统消息模板",
                            "wxid变量会生成可点击资料链接",
                            leaveNoticeText,
                            groupLeaveNoticeVariables,
                            minLines = 3
                        ) { leaveNoticeText = it }
                    }
                    InsetDivider()
                    SwitchRow(
                        inviteNoticeEnabled,
                        "邀请详情",
                        "检测到邀请进群后插入邀请者、被邀请者和累计邀请次数",
                        onCheckedChange = {
                            inviteNoticeEnabled = it
                            sp.edit().putBoolean(GroupLeaveMonitorSettings.KEY_INVITE_DETAIL_ENABLE, it).apply()
                        }
                    )
                    if (inviteNoticeEnabled) {
                        InsetDivider()
                        VariableInputRow(
                            "邀请详情系统消息模板",
                            "邀请者和被邀请者wxid会生成可点击资料链接",
                            inviteNoticeText,
                            groupInviteNoticeVariables,
                            minLines = 4
                        ) { inviteNoticeText = it }
                    }
                    if (leaveNoticeEnabled || inviteNoticeEnabled) {
                        InsetDivider()
                        PopupChoiceRow(
                            title = "适用群聊",
                            summary = systemNoticeScopeLabel(noticeScope, GroupLeaveMonitorSettings.NOTICE_SCOPE_SPECIFIC),
                            options = systemNoticeScopeChoices(
                                GroupLeaveMonitorSettings.NOTICE_SCOPE_ALL,
                                GroupLeaveMonitorSettings.NOTICE_SCOPE_SPECIFIC
                            ),
                            currentValue = noticeScope,
                            onValueChanged = { noticeScope = it }
                        )
                        if (noticeScope == GroupLeaveMonitorSettings.NOTICE_SCOPE_SPECIFIC) {
                            InsetDivider()
                            ActionRow("选择指定群聊", systemNoticeGroupSummary(noticeGroups)) {
                                groupPicker = ContactPickerRequest(
                                    title = "选择系统消息群聊",
                                    mode = ContactPickerMode.GROUPS,
                                    multiSelect = true,
                                    existingValue = noticeGroups,
                                    onValue = { noticeGroups = it }
                                )
                            }
                        }
                    }
                    InsetDivider()
                    ColorPickerRow(
                        "wxid颜色",
                        "退群和邀请详情里的 wxid 链接颜色",
                        wxidColor,
                        allowGradient = false,
                        onReset = { wxidColor = GroupLeaveMonitorSettings.DEFAULT_WXID_COLOR }
                    ) {
                        wxidColor = it.take(9)
                    }
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "进退群回复") }
            item {
                SettingsCard {
                    SwitchRow(
                        sp,
                        GroupLeaveMonitorSettings.KEY_REPLY_ENABLE,
                        "启用自动回复",
                        "只对下方监听群生效，默认关闭",
                        GroupLeaveMonitorSettings.DEFAULT_REPLY_ENABLE
                    )
                    InsetDivider()
                    SwitchRow(
                        sp,
                        GroupLeaveMonitorSettings.KEY_JOIN_REPLY_ENABLE,
                        "进群回复",
                        "检测到新成员进群后发送欢迎内容",
                        GroupLeaveMonitorSettings.DEFAULT_JOIN_REPLY_ENABLE
                    )
                    InsetDivider()
                    SwitchRow(
                        sp,
                        GroupLeaveMonitorSettings.KEY_LEFT_REPLY_ENABLE,
                        "退群回复",
                        "检测到成员退群后发送退群内容",
                        GroupLeaveMonitorSettings.DEFAULT_LEFT_REPLY_ENABLE
                    )
                    InsetDivider()
                    ActionRow("监听群与专属设置", groupSelectionSummary(listenGroups)) {
                        showGroupManager = true
                    }
                    InsetDivider()
                    ActionRow(
                        "回复模板管理",
                        if (replyTemplates.isEmpty()) "暂无模板，进入后添加批量配置" else "${replyTemplates.size} 个模板，进入后修改或删除"
                    ) {
                        showTemplateManager = true
                    }
                    InsetDivider()
                    ActionRow(
                        "批量套用模板",
                        if (replyTemplates.isEmpty()) "先新增模板，再批量绑定监听群" else groupLeaveTemplateBindingSummary(replyTemplateBindings, replyTemplates)
                    ) {
                        showBatchTemplateBinding = true
                    }
                    InsetDivider()
                    NumberInputRow("整体延迟", "单位秒，0-600", delaySeconds) { delaySeconds = it }
                    InsetDivider()
                    PopupChoiceRow(
                        title = "提示类型",
                        summary = groupPromptTypeLabel(promptType),
                        options = groupPromptTypeChoices(),
                        currentValue = promptType,
                        onValueChanged = {
                            promptType = it
                        }
                    )
                    if (promptType == GroupLeaveMonitorSettings.PROMPT_BOTH) {
                        InsetDivider()
                        PopupChoiceRow(
                            title = "文本+卡片顺序",
                            summary = groupBothOrderLabel(bothOrder),
                            options = groupBothOrderChoices(),
                            currentValue = bothOrder,
                            onValueChanged = {
                                bothOrder = it
                            }
                        )
                    }
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "文本模板") }
            item {
                SettingsCard {
                    VariableInputRow(
                        title = "进群文本",
                        summary = "多个模板用 || 分隔随机选择",
                        value = joinText,
                        variables = groupMemberTemplateVariables,
                        minLines = 4,
                        onValueChange = { joinText = it }
                    )
                    InsetDivider()
                    VariableInputRow(
                        title = "退群文本",
                        summary = "多个模板用 || 分隔随机选择",
                        value = leftText,
                        variables = groupMemberTemplateVariables,
                        minLines = 4,
                        onValueChange = { leftText = it }
                    )
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "卡片模板") }
            item {
                SettingsCard {
                    VariableInputRow("进群卡片标题", "支持变量", joinCardTitle, groupMemberTemplateVariables) { joinCardTitle = it }
                    InsetDivider()
                    VariableInputRow("进群卡片描述", "支持变量", joinCardDesc, groupMemberTemplateVariables, minLines = 3) { joinCardDesc = it }
                    InsetDivider()
                    VariableInputRow("退群卡片标题", "支持变量", leftCardTitle, groupMemberTemplateVariables) { leftCardTitle = it }
                    InsetDivider()
                    VariableInputRow("退群卡片描述", "支持变量", leftCardDesc, groupMemberTemplateVariables, minLines = 3) { leftCardDesc = it }
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "媒体") }
            item {
                SettingsCard {
                    PopupChoiceRow(
                        title = "媒体顺序",
                        summary = groupMediaOrderLabel(mediaOrder),
                        options = groupMediaOrderChoices(),
                        currentValue = mediaOrder,
                        onValueChanged = {
                            mediaOrder = it
                        }
                    )
                    InsetDivider()
                    InputRow("媒体类型顺序", "英文逗号分隔：image,voice,emoji,video,file,favorite", mediaSequence) { mediaSequence = it }
                    InsetDivider()
                    GroupMemberMediaRow(context, "进群图片", joinImages, RedPacketRuleConfig.REPLY_IMAGE) { joinImages = it }
                    InsetDivider()
                    GroupMemberMediaRow(context, "退群图片", leftImages, RedPacketRuleConfig.REPLY_IMAGE) { leftImages = it }
                    InsetDivider()
                    GroupMemberMediaRow(context, "进群语音", joinVoices, RedPacketRuleConfig.REPLY_VOICE) { joinVoices = it }
                    InsetDivider()
                    GroupMemberMediaRow(context, "退群语音", leftVoices, RedPacketRuleConfig.REPLY_VOICE) { leftVoices = it }
                    InsetDivider()
                    GroupMemberMediaRow(context, "进群表情", joinEmojis, RedPacketRuleConfig.REPLY_EMOJI) { joinEmojis = it }
                    InsetDivider()
                    GroupMemberMediaRow(context, "退群表情", leftEmojis, RedPacketRuleConfig.REPLY_EMOJI) { leftEmojis = it }
                    InsetDivider()
                    GroupMemberMediaRow(context, "进群视频", joinVideos, RedPacketRuleConfig.REPLY_VIDEO) { joinVideos = it }
                    InsetDivider()
                    GroupMemberMediaRow(context, "退群视频", leftVideos, RedPacketRuleConfig.REPLY_VIDEO) { leftVideos = it }
                    InsetDivider()
                    GroupMemberMediaRow(context, "进群文件", joinFiles, RedPacketRuleConfig.REPLY_FILE) { joinFiles = it }
                    InsetDivider()
                    GroupMemberMediaRow(context, "退群文件", leftFiles, RedPacketRuleConfig.REPLY_FILE) { leftFiles = it }
                    InsetDivider()
                    GroupMemberMediaRow(
                        context,
                        "进群收藏",
                        joinFavorites,
                        RedPacketRuleConfig.REPLY_FAVORITE,
                        onValueChange = { joinFavorites = it },
                        onFavoritePicker = { favoritePicker = it }
                    )
                    InsetDivider()
                    GroupMemberMediaRow(
                        context,
                        "退群收藏",
                        leftFavorites,
                        RedPacketRuleConfig.REPLY_FAVORITE,
                        onValueChange = { leftFavorites = it },
                        onFavoritePicker = { favoritePicker = it }
                    )
                }
            }
            item { SmallTitle(modifier = Modifier.padding(top = 10.dp), text = "精细延迟") }
            item {
                SettingsCard {
                    NumberInputRow("提示延迟", "单位 ms", promptDelay) { promptDelay = it }
                    InsetDivider()
                    NumberInputRow("图片延迟", "单位 ms", imageDelay) { imageDelay = it }
                    InsetDivider()
                    NumberInputRow("语音延迟", "单位 ms", voiceDelay) { voiceDelay = it }
                    InsetDivider()
                    NumberInputRow("表情延迟", "单位 ms", emojiDelay) { emojiDelay = it }
                    InsetDivider()
                    NumberInputRow("视频延迟", "单位 ms", videoDelay) { videoDelay = it }
                    InsetDivider()
                    NumberInputRow("文件延迟", "单位 ms", fileDelay) { fileDelay = it }
                    InsetDivider()
                    NumberInputRow("收藏延迟", "单位 ms", favoriteDelay) { favoriteDelay = it }
                }
            }
        }
    }
        }
    }
}
