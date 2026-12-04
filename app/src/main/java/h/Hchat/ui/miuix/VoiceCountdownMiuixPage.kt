package h.Hchat.ui.miuix

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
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
import androidx.compose.ui.unit.sp
import h.Hchat.hooks.items.voicecountdown.VoiceCountdownRuntime
import h.Hchat.hooks.items.voicecountdown.VoiceCountdownSettings
import h.Hchat.ui.FeatureSettingsProvider
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle

@Composable
internal fun VoiceCountdownMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val listState = rememberLazyListState()
    val scrollBehavior = MiuixScrollBehavior()
    var enabled by remember { mutableStateOf(VoiceCountdownSettings.enabled(context)) }

    PageScaffold(
        title = provider.title(),
        largeTitle = provider.title(),
        scrollBehavior = scrollBehavior,
        onBack = onBack,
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
            item { SmallTitle(text = "语音播放") }
            item {
                SettingsCard {
                    SwitchRow(
                        checked = enabled,
                        title = "显示播放倒计时",
                        summary = "播放语音消息时，在会话标题（昵称）后面追加剩余秒数；暂停、停止或播放结束自动恢复",
                        onCheckedChange = {
                            enabled = it
                            VoiceCountdownSettings.setEnabled(context, it)
                            VoiceCountdownRuntime.notifySettingsChanged()
                        }
                    )
                }
            }
            item { SmallTitle(text = "说明") }
            item {
                SettingsCard {
                    InfoRow(
                        title = "生效范围",
                        value = "只对短语音（≤60 秒且来源为语音文件）生效，不影响音乐和视频播放"
                    )
                    InfoRow(
                        title = "显示位置",
                        value = "聊天页标题栏，昵称后面（不改语音气泡，也不弹浮窗）"
                    )
                }
            }
        }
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
