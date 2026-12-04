package h.Hchat.ui.miuix

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import h.Hchat.BuildConfig
import h.Hchat.hooks.items.script.market.PluginMarketClient
import h.Hchat.hooks.items.script.market.PluginMarketSettings
import h.Hchat.preferences.HchatStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

internal const val MODULE_UPDATE_CACHE_VERSION_NAME = "cached_version_name"
internal const val MODULE_UPDATE_CACHE_VERSION_CODE = "cached_version_code"
internal const val MODULE_UPDATE_CACHE_NOTES = "cached_release_notes"
internal const val MODULE_UPDATE_CACHE_DOWNLOAD = "cached_download_url"

internal const val HELP_USAGE_TEXT = "从其他 Hchat 模块切换过来时：\n" +
    "1. 先关闭旧模块里注入的功能（或直接卸载旧模块）并重启微信，避免两套 Hook 同时工作；\n" +
    "2. 若出现卡顿、界面错乱、功能重复或设置不生效，请到「设置 → 调试 → 清理模块配置」，清理后立即重启微信；\n" +
    "3. 清理会删除 Hchat 的配置、缓存和日志（不可恢复），需要重新设置功能；\n" +
    "4. 功能开关在首页「实用 / 娱乐」分组中，也可以先搜索功能名再进入设置页。"

internal const val HELP_FEEDBACK_TEXT = "反馈问题时请按下面步骤操作，方便快速定位：\n" +
    "1. 进入「设置 → 调试」；\n" +
    "2. 打开「输出模块调试日志」；\n" +
    "3. 重启微信（让日志从启动开始完整记录）；\n" +
    "4. 按原来的步骤复现问题；\n" +
    "5. 回到「设置 → 调试」，点「导出并分享 Hchat 日志」，把日志文件发给我；\n" +
    "6. 同时说明：复现步骤、期望结果、实际结果、微信版本和 Hchat 版本。\n" +
    "如果是闪退或崩溃，也可以导出「崩溃记录」一起提供。"

internal const val HELP_GATE_PREFS = "Hchat_help_gate"
internal const val HELP_GATE_SHOWN = "first_use_help_shown"

internal object HelpGate {
    fun shouldShowFirstUse(context: Context): Boolean =
        !HchatStorage.preferences(context, HELP_GATE_PREFS).getBoolean(HELP_GATE_SHOWN, false)

    fun markShown(context: Context) {
        HchatStorage.preferences(context, HELP_GATE_PREFS).edit().putBoolean(HELP_GATE_SHOWN, true).apply()
    }
}

/** 首次进入模块（同意协议后）弹出使用说明与反馈说明；设置页也可再次打开。 */
@Composable
internal fun FirstUseHelpDialog(context: Context, onClose: () -> Unit) {
    WindowDialog(
        show = true,
        title = "欢迎使用 Hchat",
        onDismissRequest = {
            HelpGate.markShown(context)
            onClose()
        },
        content = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "使用说明",
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 14.sp
                )
                Text(
                    text = HELP_USAGE_TEXT,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp, bottom = 14.dp)
                )
                Text(
                    text = "反馈说明",
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 14.sp
                )
                Text(
                    text = HELP_FEEDBACK_TEXT,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    )
}

/** 设置-关于下方的帮助与反馈入口（可再次打开使用/反馈说明）。 */
@Composable
internal fun HelpEntryCard(context: Context) {
    var showDialog by remember { mutableStateOf(false) }
    SettingsCard {
        ActionRow(
            title = "使用说明与反馈",
            summary = "从其他 Hchat 模块切换、卡顿清理、如何导出日志反馈问题"
        ) { showDialog = true }
    }
    if (showDialog) {
        WindowDialog(
            show = true,
            title = "使用说明与反馈",
            onDismissRequest = { showDialog = false },
            content = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = "使用说明",
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 14.sp
                    )
                    Text(
                        text = HELP_USAGE_TEXT,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 6.dp, bottom = 14.dp)
                    )
                    Text(
                        text = "反馈说明",
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = 14.sp
                    )
                    Text(
                        text = HELP_FEEDBACK_TEXT,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        )
    }
}

/** 设置首页常驻的更新提示入口：有缓存的新版本时显示。 */
@Composable
internal fun UpdateEntryCard(context: Context) {
    val activity = context as? Activity
    val prefs = remember { HchatStorage.preferences(context, MODULE_UPDATE_PREFS) }
    val cached = remember { readCachedModuleUpdate(prefs) }
    var showDialog by remember { mutableStateOf(false) }
    if (cached == null || prefs.getInt(MODULE_UPDATE_IGNORED_CODE, -1) == cached.versionCode) return
    SettingsCard {
        ActionRow(
            title = "发现新版本 " + cached.versionName,
            summary = "点击查看更新内容并下载"
        ) { showDialog = true }
    }
    if (showDialog) {
        ModuleUpdateDialog(
            context = context,
            activity = activity,
            update = cached,
            prefs = prefs,
            onDismiss = { showDialog = false }
        )
    }
}

/** 读取上次检查更新缓存（仅当版本号高于当前安装版本时返回）。 */
internal fun readCachedModuleUpdate(prefs: android.content.SharedPreferences): ModuleUpdateInfo? {
    val code = prefs.getInt(MODULE_UPDATE_CACHE_VERSION_CODE, 0)
    val name = prefs.getString(MODULE_UPDATE_CACHE_VERSION_NAME, "").orEmpty()
    if (code <= BuildConfig.VERSION_CODE || name.isBlank()) return null
    return ModuleUpdateInfo(
        versionName = name,
        versionCode = code,
        releaseNotes = prefs.getString(MODULE_UPDATE_CACHE_NOTES, "").orEmpty(),
        downloadUrl = prefs.getString(MODULE_UPDATE_CACHE_DOWNLOAD, "").orEmpty()
    )
}

internal fun cacheModuleUpdate(prefs: android.content.SharedPreferences, info: ModuleUpdateInfo) {
    prefs.edit()
        .putString(MODULE_UPDATE_CACHE_VERSION_NAME, info.versionName)
        .putInt(MODULE_UPDATE_CACHE_VERSION_CODE, info.versionCode)
        .putString(MODULE_UPDATE_CACHE_NOTES, info.releaseNotes)
        .putString(MODULE_UPDATE_CACHE_DOWNLOAD, info.downloadUrl)
        .apply()
}