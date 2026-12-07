package h.Hchat.ui.miuix

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import h.Hchat.hooks.items.videotovoice.VideoToVoiceSettings
import h.Hchat.ui.FeatureSettingsProvider
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle

@Composable
internal fun VideoToVoiceMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val sp: SharedPreferences = remember(context) { VideoToVoiceSettings.preferences(context) }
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
                        key = VideoToVoiceSettings.KEY_ENABLE,
                        title = "启用视频转语音",
                        summary = "关闭后长按视频消息不再显示「转语音发送」",
                        defaultValue = VideoToVoiceSettings.DEFAULT_ENABLE
                    )
                }
            }
            item { SmallTitle(text = "使用方法") }
            item {
                SettingsCard {
                    InfoRow(label = "1. 长按视频消息", value = "选择「转语音发送」")
                    InfoRow(label = "2. 选择发送对象", value = "支持搜索好友/群聊")
                    InfoRow(label = "3. 自动转换", value = "提取声音并发送语音")
                }
            }
            item { SmallTitle(text = "限制") }
            item {
                SettingsCard {
                    InfoRow(label = "语音时长", value = "最长 60 秒")
                    InfoRow(label = "视频文件", value = "需已保存在本机")
                }
            }
            item { SmallTitle(text = "说明") }
            item {
                SettingsCard {
                    InfoRow(label = "超过 60 秒", value = "会提示无法转换")
                    InfoRow(label = "未下载视频", value = "先播放一次再试")
                }
            }
        }
    }
}
