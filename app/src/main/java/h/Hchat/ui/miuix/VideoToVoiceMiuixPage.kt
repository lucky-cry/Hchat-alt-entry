package h.Hchat.ui.miuix

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import android.content.SharedPreferences
import androidx.compose.runtime.remember
import h.Hchat.hooks.items.videotovoice.VideoToVoiceSettings
import androidx.compose.foundation.layout.fillMaxWidth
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
        onBack = onBack,
        bottomBar = { BottomActionBar("返回", onBack) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 84.dp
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
                    ActionRow(
                        title = "长按视频消息",
                        summary = "在聊天里长按一条视频消息，选择「转语音发送」"
                    ) {}
                    ActionRow(
                        title = "自动转换并发送",
                        summary = "提取视频里的声音转成微信语音，然后选择发送对象"
                    ) {}
                }
            }
            item { SmallTitle(text = "限制") }
            item {
                SettingsCard {
                    ActionRow(
                        title = "时长限制",
                        summary = "微信语音最长 60 秒，超过 60 秒的视频会提示无法转换"
                    ) {}
                    ActionRow(
                        title = "视频文件",
                        summary = "需要视频已保存在本机；未下载的视频请先播放一次再试"
                    ) {}
                }
            }
        }
    }
}
