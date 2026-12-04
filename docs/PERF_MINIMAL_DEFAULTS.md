# 极简默认值方案（性能 A/B）

目标：把"装上即生效"的默认功能从 **59 个**降到 **6 个左右**，让模块在
"什么都不设置"的情况下接近 6.6.6 的流畅度，同时保留日常最常用的能力。

## 一、现状数据

- 注册功能：**97** 个
- 覆写 `isEnabled`（自行读设置、默认多为关）：**38**
- **未覆写 `isEnabled`，走全局默认 `true`**：**59**

`Feature.isEnabled` 的默认实现：

```kotlin
fun isEnabled(context: FeatureContext): Boolean {
    return context.configStore().getGlobalBoolean(featureId() + "_enabled", true)  // ← true
}
```

后果：用户只装了模块、没动任何开关，也会安装这 59 个功能的全部 Hook。
日志实测启动 30 秒内完成 **79 次** `DexInstall done`（每个都可能是 DexKit 查询）。

## 二、三档方案

### 方案 A｜极简（推荐先做 A/B 用）

默认开启 **6 个**，其余 53 个改为默认关：

| featureId | 名称 | 理由 |
|---|---|---|
| `anti_recall` | 防撤回 | 旗舰功能，行绑定已优化到 ~0 开销 |
| `quick_mark_read` | 快捷已读 | 极轻，单点 Hook |
| `link_parse` | 链接解析 | 仅消息到达时触发 |
| `emoji_save` | 保存表情 | 单点菜单 Hook |
| `voice_preview` | 语音消息预览 | 单点 |
| `hide_chat_avatar` | 隐藏头像 | 轻量视觉 |

预期：`DexInstall` 从 79 → 约 10 次；聊天页 Hook 密度大幅下降。

### 方案 B｜标准

在方案 A 基础上再加 6 个：`message_bubble`、`round_avatar`、`hide_chat_menu`、
`quick_contact_edit`、`chat_toolbar`、`conversation_group`。

### 方案 C｜只关重功能

保持多数默认开，只把这几类关掉（开销最大）：

```text
moments_auto_refresh / zombie_check / auto_reply / auto_message_forward
script_plugin / protobuf_packet / moments_auto_like / moments_auto_comment
conversation_tabs / custom_bottom_bar / floating_shortcut_menu / home_text_color
```

## 三、实施步骤（方案 A）

### 1. 改默认值

`h/Hchat/hooks/core/Feature.kt`

```kotlin
fun isEnabled(context: FeatureContext): Boolean {
    return context.configStore().getGlobalBoolean(featureId() + "_enabled", false)
}
```

### 2. 白名单常量

新增 `h/Hchat/hooks/core/DefaultEnabledFeatures.kt`：

```kotlin
object DefaultEnabledFeatures {
    val IDS = setOf(
        "anti_recall", "quick_mark_read", "link_parse",
        "emoji_save", "voice_preview", "hide_chat_avatar"
    )
}
```

`Feature.isEnabled` 默认值改为 `featureId() in DefaultEnabledFeatures.IDS`。

### 3. 老用户迁移（关键，不能默认把用户已有配置清掉）

新增 `DefaultsRevision`：

- 常量 `CURRENT = 2`，prefs key `defaults_revision`
- 启动时若 `defaults_revision < 2`：
  1. 对**所有不在白名单**的 featureId，若配置里**没有显式键**，写入 `false`；
  2. 写入 `defaults_revision = 2`。
- 已显式设置过的用户不受影响；
- 白名单功能不写键，继续走默认 true。

### 4. 设置页提示

在"功能"列表顶部加一行说明：

> 本版起默认只开启核心功能以降低资源占用，其余功能可在此按需开启。

### 5. 验证

- `adb shell dumpsys` 无需；看模块日志 `DexInstall done` 条数应从 ~79 降到 ~10；
- 打开聊天时 `耗时 ChattingProxy扫描` 只在开启聊天分组时出现；
- 连续打开 5 个会话，无掉帧。

## 四、风险

| 风险 | 处理 |
|---|---|
| 老用户升级后功能"消失" | 迁移只写未显式设置的键；设置页加提示；发布说明写明 |
| 某些功能其实被用户依赖 | 先出 A 的测试包做 A/B，不直接进正式版 |
| 白名单选错 | 白名单集中在 `DefaultEnabledFeatures.IDS`，一行即可调整 |
| `isEnabled` 语义变化影响 38 个覆写类 | 不受影响：它们自己实现，默认值改的是**未覆写**那 59 个 |

## 五、A/B 对照方法

1. 装方案 A 包 → 不改任何设置 → 重启微信 → 打开 5 个会话
2. 与 6.6.6 对比主观流畅度
3. 抓日志对比 `DexInstall done` 数量与 `耗时` 行

## 六、后续可选优化（不在本方案内）

- 首页投影在 Launcher onResume 的 SQL 重读：无分组时早退
- `DexInstallScheduler` 增加"用户正在交互时暂停"的调度窗口
