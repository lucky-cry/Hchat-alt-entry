package h.Hchat.ui.miuix

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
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
import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.items.stepmodify.StepModifySettings
import h.Hchat.ui.FeatureSettingsProvider
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTitle

@Composable
internal fun StepModifyMiuixPage(
    context: Context,
    provider: FeatureSettingsProvider,
    onBack: () -> Unit
) {
    val sp = remember(context) { StepModifySettings.preferences(context) }
    var stepsText by remember { mutableStateOf(StepModifySettings.steps(context).toString()) }
    var rangeEnabled by remember { mutableStateOf(StepModifySettings.randomRange(context)) }
    var minText by remember { mutableStateOf(StepModifySettings.minSteps(context).toString()) }
    var maxText by remember { mutableStateOf(StepModifySettings.maxSteps(context).toString()) }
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
            item { SmallTitle(text = "目标步数") }
            item {
                SettingsCard {
                    SwitchRow(
                        checked = rangeEnabled,
                        title = "区间随机",
                        summary = "每次上报在最小值和最大值之间随机取步数",
                    ) { checked ->
                        rangeEnabled = checked
                        sp.edit().putBoolean(StepModifySettings.KEY_RANDOM_RANGE, checked).apply()
                    }
                    if (rangeEnabled) {
                        NumberInputRow(
                            title = "最小步数",
                            summary = "范围 " + StepModifySettings.MIN_STEPS + " - " + StepModifySettings.MAX_STEPS,
                            value = minText
                        ) { raw ->
                            val text = raw.filter { it.isDigit() }.take(5)
                            minText = text
                            val value = (text.toIntOrNull() ?: StepModifySettings.DEFAULT_MIN_STEPS)
                                .coerceIn(StepModifySettings.MIN_STEPS, StepModifySettings.MAX_STEPS)
                            sp.edit().putInt(StepModifySettings.KEY_MIN_STEPS, value).apply()
                        }
                        NumberInputRow(
                            title = "最大步数",
                            summary = "需大于最小步数",
                            value = maxText
                        ) { raw ->
                            val text = raw.filter { it.isDigit() }.take(5)
                            maxText = text
                            val value = (text.toIntOrNull() ?: StepModifySettings.DEFAULT_MAX_STEPS)
                                .coerceIn(StepModifySettings.MIN_STEPS, StepModifySettings.MAX_STEPS)
                            sp.edit().putInt(StepModifySettings.KEY_MAX_STEPS, value).apply()
                        }
                    } else {
                        NumberInputRow(
                            title = "固定步数",
                            summary = "范围 " + StepModifySettings.MIN_STEPS + " - " + StepModifySettings.MAX_STEPS,
                            value = stepsText
                        ) { raw ->
                            val text = raw.filter { it.isDigit() }.take(5)
                            stepsText = text
                            val value = (text.toIntOrNull() ?: StepModifySettings.DEFAULT_STEPS)
                                .coerceIn(StepModifySettings.MIN_STEPS, StepModifySettings.MAX_STEPS)
                            sp.edit().putInt(StepModifySettings.KEY_STEPS, value).apply()
                        }
                    }
                }
            }
            item { SmallTitle(text = "上传") }
            item {
                SettingsCard {
                    SwitchRow(
                        sp = sp,
                        key = StepModifySettings.KEY_AUTO_DAILY,
                        title = "每天自动上传",
                        summary = "微信启动后约 4 秒自动上报一次步数",
                        defaultValue = StepModifySettings.DEFAULT_AUTO_DAILY
                    )
                    ActionRow(
                        title = "立即上传",
                        summary = "按当前设置立即上报微信运动（区间模式会随机取值）"
                    ) { uploadSteps(context) }
                }
            }
            item { SmallTitle(text = "说明") }
            item {
                SettingsCard {
                    ActionRow(
                        title = "覆盖范围",
                        summary = "仅修改本机上报给微信运动的步数，不会修改好友看到的其他数据"
                    ) {}
                }
            }
        }
    }
}

private fun uploadSteps(context: Context) {
    val steps = StepModifySettings.resolveSteps(context)
    Thread {
        val ok = runCatching {
            WeChatApis.messages()?.uploadDeviceStep(steps.toLong()) == true
        }.getOrDefault(false)
        if (ok) {
            val sp = StepModifySettings.preferences(context)
            sp.edit().putString(StepModifySettings.KEY_LAST_UPLOAD_DATE, StepModifySettings.todayKey()).apply()
        }
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(
                context,
                if (ok) "步数已上传：" + steps else "步数上传失败，请确认微信版本与 API 可用",
                Toast.LENGTH_SHORT
            ).show()
        }
    }.start()
}
