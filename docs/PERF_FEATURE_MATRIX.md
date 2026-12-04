# 功能性能摸底（B 方案）

目的：从"只开防撤回"的极简基线出发，分批开启功能，找出哪些会明显拖慢微信，
最终得到一份"推荐默认值表"，再固化成正式版默认。

前提：**全部通过设置页开关完成，不需要重新打包**；只需在每批测试后导出一次模块日志。

## 一、测试协议（每批 5 分钟）

1. 在设置页只打开该批次的功能（其它批次保持关闭）
2. `强停微信 → 重新打开 → 等 60 秒`（等安装与首次定位完成）
3. 依次打开 5 个会话：大群、公众号、单聊、文件传输助手、任一群
4. 记录体感：`流畅 / 轻微 / 明显卡`
5. 设置 → 日志与异常 → 导出模块日志，文件名标注批次（如 `batch3`）

判定：

| 体感 | 处理 |
|---|---|
| 流畅（和极简版无差别） | 该批可长期开启 |
| 轻微 | 保留，记入"可接受" |
| 明显卡 | **二分该批**：拆两半各测一次，锁定到单个功能 |

## 二、批次划分

按"Hook 面"分组，同类功能往往命中同一热路径，便于定位。

### 批次 1｜消息行渲染（最可能卡）

```text
hchat_extra（分支扩展）  message_bubble        round_avatar
hide_chat_avatar          hide_chat_menu       home_text_color
```

### 批次 2｜首页与分组

```text
conversation_group   conversation_tabs     conversation_priority
custom_bottom_bar    floating_shortcut_menu
```

### 批次 3｜菜单与输入框

```text
quick_contact_edit   swipe_quote    message_affix
input_hint           chat_toolbar   restore_legacy_chat_input
```

### 批次 4｜消息处理与通知

```text
auto_reply        auto_message_forward   link_parse
keyword_notification  block_at_all_notification  custom_notification
```

### 批次 5｜朋友圈

```text
moments_auto_refresh  moments_auto_like    moments_auto_comment
moments_contact_filter  moments_post_notification  moments_upload_tail
sns_anti_recall
```

### 批次 6｜脚本与 Agent

```text
script_plugin   protobuf_packet   qq_music_order
```

### 批次 7｜红包与群管理

```text
auto_redpacket  auto_gift  zombie_check
group_leave_monitor  group_rename_monitor
group_chat_label  quick_group_chat_label
```

### 批次 8｜语音/个性化/系统

```text
emoji_save  emoji_collection_limit  voice_preview  voice_forward
voice_countdown  text_voice  text_speech  audio_transform
game_emoji_result  call_ringtone_block  wechat_keep_alive
cancel_module  hide_windows_online  remove_article_ads
auto_original_image  custom_friend_avatar
```

## 三、记录表模板

| 批次 | 功能数 | 体感 | DexInstall | 主线程耗时行 | 结论 |
|---|---|---|---|---|---|
| 基线（仅防撤回） | 3 | 流畅 | 10 | 0 | 基准 |
| 1 | 6 | | | | |
| 2 | 5 | | | | |
| … | | | | | |

（DexInstall / 耗时行由我根据日志统计填写）

## 四、产出

1. `docs/PERF_FEATURE_MATRIX.md`：逐功能结论表
2. 更新 `DefaultEnabledFeatures.IDS`：极简 + 用户确认常开的功能
3. 对"明显卡"的功能单独做 Hook 优化（有日志可定位到具体行）

## 五、注意事项

- 每批测完**先把该批关掉**再测下一批，避免叠加
- 同一批次至少测 2 次，排除微信自身抖动
- 如果"轻微"里出现体感差异，优先怀疑批次 1、2（热路径）
