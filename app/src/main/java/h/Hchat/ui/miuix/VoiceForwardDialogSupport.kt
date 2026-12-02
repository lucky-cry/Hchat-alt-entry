package h.Hchat.ui.miuix

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import h.Hchat.hooks.items.roundavatar.RoundAvatarSettings
import h.Hchat.hooks.items.conversationgroup.ConversationGroupPickerSupport
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

    @Composable
    internal fun DialogActionButton(
        text: String,
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
        primary: Boolean = false
    ) {
        Box(
            modifier = modifier
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (primary) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.secondaryVariant
                    }
                )
                .clickable(onClick = onClick)
                .padding(horizontal = 6.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = if (primary) Color.White else MiuixTheme.colorScheme.onSurface,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
        }
    }

    @Composable
    internal fun FavoriteVoicePreviewPlayer(
        path: String?,
        version: Int,
        loading: Boolean,
        error: String,
        knownDurationMillis: Int = 0
    ) {
        var player by remember(path, version) { mutableStateOf<MediaPlayer?>(null) }
        var prepared by remember(path, version) { mutableStateOf(false) }
        var playing by remember(path, version) { mutableStateOf(false) }
        var duration by remember(path, version, knownDurationMillis) {
            mutableStateOf(knownDurationMillis.coerceAtLeast(0))
        }
        var position by remember(path, version) { mutableStateOf(0) }
        var localError by remember(path, version) { mutableStateOf("") }

        fun seekBy(deltaMs: Int) {
            val media = player ?: return
            if (!prepared || duration <= 0) return
            val target = (position + deltaMs).coerceIn(0, duration)
            runCatching {
                media.seekTo(target)
                position = target
            }
        }

        DisposableEffect(path, version) {
            val currentPath = path
            if (!currentPath.isNullOrBlank()) {
                runCatching {
                    MediaPlayer().also { media ->
                        media.setDataSource(currentPath)
                        media.setOnPreparedListener { preparedPlayer ->
                            duration = preparedPlayer.duration.takeIf { it > 0 }
                                ?: knownDurationMillis.coerceAtLeast(0)
                            prepared = true
                            playing = false
                            position = 0
                        }
                        media.setOnCompletionListener { completed ->
                            playing = false
                            runCatching { completed.seekTo(0) }
                            position = 0
                        }
                        media.setOnErrorListener { _, _, _ ->
                            prepared = false
                            playing = false
                            localError = "预览播放失败"
                            true
                        }
                        player = media
                        media.prepareAsync()
                    }
                }.onFailure {
                    prepared = false
                    playing = false
                    localError = "预览播放失败"
                }
            }
            onDispose {
                player?.let { media ->
                    runCatching {
                        if (media.isPlaying) media.stop()
                    }
                    runCatching { media.release() }
                }
                player = null
            }
        }

        LaunchedEffect(player, playing, prepared) {
            while (prepared && playing) {
                player?.let { media ->
                    position = runCatching { media.currentPosition.coerceAtLeast(0) }.getOrDefault(position)
                    duration = runCatching { media.duration.coerceAtLeast(0) }.getOrDefault(duration)
                }
                delay(250)
            }
        }

        val message = when {
            loading -> "正在准备预览..."
            error.isNotBlank() -> error
            localError.isNotBlank() -> localError
            path.isNullOrBlank() -> "点击预览后可播放、暂停和跳转"
            !prepared -> "正在加载播放器..."
            else -> ""
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MiuixTheme.colorScheme.secondaryVariant)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(19.dp))
                            .background(
                                if (prepared) {
                                    MiuixTheme.colorScheme.primary
                                } else {
                                    MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                                }
                            )
                            .clickable(enabled = prepared) {
                                val media = player ?: return@clickable
                                if (playing) {
                                    runCatching { media.pause() }
                                    playing = false
                                } else {
                                    runCatching {
                                        media.start()
                                        playing = true
                                    }.onFailure {
                                        localError = "预览播放失败"
                                        playing = false
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (playing) "Ⅱ" else "▶",
                            color = if (prepared) Color.White else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                    }
                    Text(
                        text = "${formatTime(position)} / ${formatTime(duration)}",
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 10.dp)
                    )
                    PreviewControlButton(text = "-5", enabled = prepared) {
                        seekBy(-5000)
                    }
                    PreviewControlButton(text = "+5", enabled = prepared) {
                        seekBy(5000)
                    }
                    if (message.isNotBlank()) {
                        Text(
                            text = message,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f).padding(start = 10.dp),
                            textAlign = TextAlign.End
                        )
                    }
                }
                PreviewProgressBar(
                    progress = if (duration > 0) position.toFloat() / duration.toFloat() else 0f,
                    enabled = prepared && duration > 0,
                    onSeek = { fraction ->
                        val media = player ?: return@PreviewProgressBar
                        val target = (duration * fraction.coerceIn(0f, 1f)).toInt()
                        runCatching {
                            media.seekTo(target)
                            position = target
                        }
                    }
                )
            }
        }
    }

    @Composable
    internal fun PreviewControlButton(
        text: String,
        enabled: Boolean,
        onClick: () -> Unit
    ) {
        Box(
            modifier = Modifier
                .padding(start = 6.dp)
                .size(width = 34.dp, height = 28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (enabled) {
                        MiuixTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                    } else {
                        MiuixTheme.colorScheme.onSurface.copy(alpha = 0.04f)
                    }
                )
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                color = if (enabled) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }

    @Composable
    internal fun PreviewProgressBar(
        progress: Float,
        enabled: Boolean,
        onSeek: (Float) -> Unit
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .padding(top = 12.dp)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        onSeek(offset.x / size.width.toFloat())
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f))
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        if (enabled) {
                            MiuixTheme.colorScheme.primary
                        } else {
                            MiuixTheme.colorScheme.onSurface.copy(alpha = 0.18f)
                        }
                    )
            )
        }
    }

    internal fun formatTime(ms: Int): String {
        val totalSeconds = (ms / 1000).coerceAtLeast(0)
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return "%d:%02d".format(Locale.US, minutes, seconds)
    }

    @Composable
    internal fun ModeRow(title: String, summary: String, onClick: () -> Unit) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
                if (summary.isNotBlank()) {
                    Text(
                        text = summary,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }

    @Composable
    internal fun MultiChoiceRow(
        title: String,
        summary: String,
        selected: Boolean,
        onClick: () -> Unit
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
                if (summary.isNotBlank()) {
                    Text(
                        text = summary,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Checkbox(
                modifier = Modifier.size(22.dp),
                state = if (selected) ToggleableState.On else ToggleableState.Off,
                onClick = null
            )
        }
    }

    @Composable
    internal fun ContactFilterRow(
        filters: List<ContactFilter>,
        selected: ContactFilter,
        onSelected: (ContactFilter) -> Unit
    ) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filters, key = { it.name }) { item ->
                val active = item == selected
                Box(
                    modifier = Modifier
                        .widthIn(min = 54.dp)
                        .height(36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (active) {
                                MiuixTheme.colorScheme.primary
                            } else {
                                MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                            }
                        )
                        .clickable { onSelected(item) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = item.label,
                        color = if (active) Color.White else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                        modifier = Modifier.padding(horizontal = 10.dp)
                    )
                }
            }
        }
    }

    @Composable
    internal fun LabelFilterRow(labels: List<String>, selected: String, onSelected: (String) -> Unit) {
        if (labels.isEmpty()) {
            Text(
                text = "没有好友标签",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
            )
            return
        }
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(labels, key = { it }) { label ->
                val active = label == selected
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (active) {
                                MiuixTheme.colorScheme.primary
                            } else {
                                MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                            }
                        )
                        .clickable { onSelected(label) }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (active) Color.White else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal
                    )
                }
            }
        }
    }

    @Composable
    internal fun ConversationGroupFilterRow(
        groups: List<Pair<String, String>>,
        selected: String,
        onSelected: (String) -> Unit
    ) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(groups, key = { it.first }) { group ->
                val active = group.first == selected
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (active) MiuixTheme.colorScheme.primary
                            else MiuixTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                        )
                        .clickable { onSelected(group.first) }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = group.second,
                        color = if (active) Color.White else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }

    @Composable
    internal fun SearchBox(
        value: String,
        onValueChange: (String) -> Unit,
        placeholder: String = "搜索昵称 / 群聊备注 / wxid"
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = MiuixTheme.colorScheme.onSurface, fontSize = 14.sp),
            cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MiuixTheme.colorScheme.secondaryVariant)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            decorationBox = { innerTextField ->
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 14.sp
                    )
                }
                innerTextField()
            }
        )
    }

    @Composable
    internal fun ContactRow(contact: VoiceForwardMiuixDialog.ContactItem, selected: Boolean, onClick: () -> Unit) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ContactAvatar(contact)
            Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                Text(
                    text = contact.label,
                    color = MiuixTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Medium,
                    fontSize = 15.sp
                )
                val summary = if (contact.labels.isEmpty()) {
                    contact.id
                } else {
                    contact.id + " · " + contact.labels.joinToString(" / ")
                }
                Text(
                    text = summary,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp
                )
            }
            Checkbox(
                modifier = Modifier.size(22.dp),
                state = if (selected) ToggleableState.On else ToggleableState.Off,
                onClick = null
            )
        }
    }

    @Composable
    internal fun ContactAvatar(contact: VoiceForwardMiuixDialog.ContactItem) {
        val context = LocalContext.current
        var bitmap by remember(contact.id, contact.avatarUrl, contact.avatarBackupUrl) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(contact.id, contact.avatarUrl, contact.avatarBackupUrl) {
            bitmap = loadAvatarBitmap(contact.id, contact.avatarUrl, contact.avatarBackupUrl)
        }
        val image = bitmap
        val avatarBg = if (image == null && contact.group) {
            MiuixTheme.colorScheme.primary
        } else {
            MiuixTheme.colorScheme.secondaryVariant
        }
        val avatarTextColor = if (image == null && contact.group) {
            Color.White
        } else {
            MiuixTheme.colorScheme.onSecondaryVariant
        }
        val avatarShape = if (RoundAvatarSettings.enabled(context)) {
            RoundedCornerShape((42f * RoundAvatarSettings.radiusFactor(context)).dp)
        } else {
            RoundedCornerShape(12.dp)
        }
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(avatarShape)
                .background(avatarBg),
            contentAlignment = Alignment.Center
        ) {
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = if (contact.group) "群" else contact.label.take(1).ifEmpty { "友" },
                    color = avatarTextColor,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }

    internal enum class ContactFilter(val label: String, val title: String) {
        ALL("全部", "全部联系人"),
        FRIENDS("好友", "好友"),
        GROUPS("群聊", "群聊"),
        OFFICIALS("公众号", "公众号"),
        LABELS("标签", "标签好友"),
        CHAT_GROUPS("分组", "聊天分组")
    }

    @Composable
    internal fun PositionedWindowDialog(
        show: Boolean,
        title: String,
        position: VoiceForwardMiuixDialog.DialogPosition,
        onDismissRequest: () -> Unit,
        content: @Composable () -> Unit
    ) {
        if (position != VoiceForwardMiuixDialog.DialogPosition.TOP) {
            WindowDialog(
                show = show,
                title = title,
                onDismissRequest = onDismissRequest,
                maxWidth = 560.dp,
                largeScreen = position == VoiceForwardMiuixDialog.DialogPosition.CENTER,
                cornerRadius = if (position == VoiceForwardMiuixDialog.DialogPosition.CENTER) 32.dp else null,
                content = content
            )
            return
        }
        if (!show) return

        val navigationState = rememberNavigationEventState(currentInfo = NavigationEventInfo.None)
        NavigationBackHandler(
            state = navigationState,
            isBackEnabled = true,
            onBackCompleted = onDismissRequest
        )
        val alignment = when (position) {
            VoiceForwardMiuixDialog.DialogPosition.TOP -> Alignment.TopCenter
            VoiceForwardMiuixDialog.DialogPosition.CENTER -> Alignment.Center
            VoiceForwardMiuixDialog.DialogPosition.BOTTOM -> Alignment.BottomCenter
        }
        val maxHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.8f).coerceAtLeast(240.dp)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.windowDimming)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .pointerInput(onDismissRequest) {
                    detectTapGestures { onDismissRequest() }
                }
                .padding(12.dp)
        ) {
            Column(
                modifier = Modifier
                    .align(alignment)
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .clip(RoundedCornerShape(32.dp))
                    .background(MiuixTheme.colorScheme.background)
                    .padding(24.dp)
            ) {
                if (title.isNotBlank()) {
                    Text(
                        text = title,
                        color = MiuixTheme.colorScheme.onBackground,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                    )
                }
                content()
            }
        }
    }

    @Composable
    internal fun DialogTheme(context: Context, content: @Composable () -> Unit) {
        val colors = if ((context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
            == Configuration.UI_MODE_NIGHT_YES
        ) {
            darkColorScheme()
        } else {
            lightColorScheme()
        }
        MiuixTheme(colors = colors, content = content)
    }

    internal fun show(
        activity: Activity,
        onDismiss: () -> Unit,
        content: @Composable (() -> Unit) -> Unit
    ): VoiceForwardMiuixDialog.DialogHandle {
        val decor = activity.window?.decorView as? ViewGroup ?: return EmptyHandle
        val owner = DialogComposeOwner()
        val closed = AtomicBoolean(false)
        val root = FrameLayout(activity).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        owner.install(decor)
        owner.install(root)
        owner.attach()
        lateinit var compose: ComposeView
        val closeDialog = close@{
            if (!closed.compareAndSet(false, true)) return@close
            val cleanup = {
                runCatching { compose.disposeComposition() }
                runCatching { (root.parent as? ViewGroup)?.removeView(root) }
                runCatching { owner.clear(root) }
                runCatching { owner.clear(decor) }
                runCatching { owner.destroy() }
                runCatching { onDismiss() }
                Unit
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                cleanup()
            } else {
                activity.runOnUiThread { cleanup() }
            }
        }
        compose = ComposeView(activity).apply {
            owner.install(this)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setContent {
                CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                    DialogTheme(activity) {
                        content(closeDialog)
                    }
                }
            }
        }
        root.addView(
            compose,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        decor.addView(root)
        root.requestFocus()
        return object : VoiceForwardMiuixDialog.DialogHandle {
            override fun close() = closeDialog()
            override fun isShowing(): Boolean = !closed.get()
        }
    }

    internal fun postAfterDialogClose(activity: Activity, action: () -> Unit) {
        val decor = activity.window?.decorView ?: return
        decor.postOnAnimation {
            if (!activity.isFinishing && !activity.isDestroyed) action()
        }
    }

    internal object EmptyHandle : VoiceForwardMiuixDialog.DialogHandle {
        override fun close() = Unit
        override fun isShowing(): Boolean = false
    }

    internal class DialogComposeOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner,
        NavigationEventDispatcherOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateRegistryController = SavedStateRegistryController.create(this)
        private val store = ViewModelStore()
        private val navigationDispatcher = NavigationEventDispatcher()
        private var restored = false

        override val lifecycle: Lifecycle
            get() = lifecycleRegistry

        override val savedStateRegistry: SavedStateRegistry
            get() = savedStateRegistryController.savedStateRegistry

        override val viewModelStore: ViewModelStore
            get() = store

        override val navigationEventDispatcher: NavigationEventDispatcher
            get() = navigationDispatcher

        fun install(view: View) {
            EmbeddedComposeOwnerInstaller.install(view, this, this, this, this)
        }

        fun clear(view: View) {
            EmbeddedComposeOwnerInstaller.clear(view)
        }

        fun attach() {
            if (!restored) {
                savedStateRegistryController.performRestore(Bundle.EMPTY)
                restored = true
            }
            lifecycleRegistry.currentState = Lifecycle.State.CREATED
            lifecycleRegistry.currentState = Lifecycle.State.STARTED
            lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() {
            if (lifecycleRegistry.currentState != Lifecycle.State.DESTROYED) {
                lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
            }
            navigationDispatcher.dispose()
            store.clear()
        }
    }
