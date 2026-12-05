# 已知未解决问题：分组页返回时出现“非好友”页

- 状态：**已解决（2026-12-05）**
- 首次记录：2026-11-28
- 影响范围：微信 8.0.80 / 3220 / arm64，Hchat 6.6.60-test 至 6.6.82-test 均复现
- 相关代码：
  - `app/src/main/java/h/Hchat/hooks/items/conversationgroup/ConversationGroupClickBridge.kt`
  - `app/src/main/java/h/Hchat/hooks/items/conversationgroup/ConversationGroupRuntime.kt`

## 现象

1. 重启微信后第一次进入聊天分组，原生分组列表显示正常。
2. 按返回时，不直接回微信首页，而是进入“非好友”聊天页。
3. 再按一次返回才回微信首页。
4. 再次进入分组时，会先闪一下“非好友”页，然后才进入分组列表。

## 稳定复现步骤

1. 安装测试包，重启微信。
2. 进入任意虚拟聊天分组，确认原生列表正常。
3. 按一次返回，停在“非好友”页。
4. 再按一次返回，回到微信首页。
5. 再次进入同一分组，观察“非好友”页闪屏。

## 关键日志证据

诊断日志（6.6.79+）显示：

```text
[Diag] Fragment命中: fragment=com.tencent.mm.ui.chatting.ChattingUIFragment
activity=com.tencent.mm.ui.LauncherUI ... added=true resumed=true
```

原生分组页关闭时：

```text
[Diag] Activity finish: com.tencent.mm.ui.conversation.ConvBoxServiceConversationUI
[Diag] Activity performPause: ... ConvBoxServiceConversationUI
```

随后：

```text
[Diag] Activity performPause: com.tencent.mm.ui.LauncherUI
[Diag] ChattingUIProxy 命中: activity=com.tencent.mm.ui.LauncherUI nativeKnown=true
```

说明：

- 底层不是单独的 ChattingUI Activity，而是 **LauncherUI + ChattingUIFragment**
- 原生分组页关闭后，LauncherUI 会重新挂载虚拟分组的 ChattingUIFragment
- Hchat 能移除该 Fragment，但移除发生在微信恢复之后，仍会有一层“非好友”页露出
- 首页点击桥日志始终没有出现 `点击桥命中`
  - 说明现代首页点击并没有被 `RecyclerView.OnItemTouchListener` 拦截
  - 微信内部先创建了 ChattingUI/ChattingUIFragment，Hchat 只能事后清理

## 已经尝试过的方案

| 版本 | 方案 | 结果 |
|---|---|---|
| 6.6.60 | `Activity.startActivity` Intent 重定向到 `ConvBoxServiceConversationUI` | 分组入口正常，但返回问题仍存在 |
| 6.6.67 | 原生分组页内禁止再叠加自绘浮层 | 不再显示自绘页，但底层聊天页仍存在 |
| 6.6.73 | 点击/代理统一直接打开原生列表 | 原生列表正常，仍有底层 ChattingUIFragment |
| 6.6.75 | 打开原生页后调用 `fragment.finish()` | 未能移除 FragmentManager 中的实例 |
| 6.6.76 | `FragmentManager.remove()` 移除 ChattingUIFragment | 首次可移除，但微信会重新创建 |
| 6.6.77 | 再次命中时再次移除 | 仍有重新创建时序问题 |
| 6.6.78 | 在 `ChattingUIProxy` 构造前拦截 | 构造阶段 Activity 已经是原生页，拦截不完整 |
| 6.6.80 | 原生页 finish 后 2.5 秒返回保护期 | 能避免立刻重开分组，但非好友页仍会露出 |
| 6.6.81 | 原生分组页内部 ChattingUIFragment 不再误移除 | 修复了误操作，但返回问题未解决 |
| 6.6.82 | 点击桥递归查找虚拟 talker + `getItem` 回退 | 首页点击桥仍无命中日志，未从源头阻止 ChattingUI |

## 当前根因判断

当前最可能的根因不是“原生分组页无法打开”，而是：

1. 微信 8.0.80 新版首页点击不走 Hchat 能拦截的 Activity 启动路径
2. 微信自身先创建 `ChattingUIFragment` / `ChattingUIProxy`
3. Hchat 随后把原生分组页盖上去
4. 从原生分组页返回时，微信恢复底层 ChattingUIFragment，于是出现“非好友”页
5. 只调 `fragment.finish()` 或在 `onResume` 后 remove，都存在“微信恢复页面 → Hchat 清理”的时序差，无法彻底避免闪屏

## 推荐下一步

优先级从高到低：

### 方案 A：拦截微信 `startChatting` / `ChattingUIProxy.onInit` 的入口

- 用 DexSQL 确认 `MMFragmentActivity.startChatting` 或 `ChattingUIProxy.onInit(IZ)` 的调用参数
- 在虚拟分组 talker 下：
  - 直接启动 `ConvBoxServiceConversationUI`
  - 阻止原始 ChattingUI 初始化（如果方法有返回值/可替换参数）
- 这是唯一能在“聊天页创建前”切断虚拟分组的路径

### 方案 B：Hook LauncherUI 的 Fragment 恢复

- Hook `LauncherUI.onResume` 或 FragmentManager 恢复流程
- 在虚拟分组 ChattingUIFragment 被加入前拦截
- 或使用 `FragmentManager` 事务 `commitNow` 在布局前移除
- 需要处理微信重新创建 Fragment 的时序，不能只做一次性移除

### 方案 C：放弃“原生分组页 + ChattingUI 重定向”混合方案

- 改成独立的全屏原生 Activity/Fragment 承载分组列表
- 不经过 ChattingUI 栈
- 代价是需要重新实现列表查询、点击、返回和未读逻辑
- 这是最彻底、但工作量最大的方案

## 当前代码处置

- 6.6.82-test 中的诊断日志、返回保护期、Fragment 清理逻辑暂时保留在测试分支，**不要据此认为问题已修复**
- 不要把 6.6.82-test 作为正式版发布
- 下一次处理时先读本文，从方案 A 开始验证，不要继续在“事后 remove Fragment”方向反复打补丁

## 验收用例

只有以下全部通过才算解决：

1. 冷启动后第一次进入分组正常
2. 返回一次直接回微信首页
3. 返回后不出现“非好友”页
4. 再次进入分组不闪“非好友”页
5. 连续进入不同分组正常
6. 分组内点击会话、返回分组、再返回首页正常
7. 子分组层级返回正常
8. 日志中不再出现虚拟分组的 `ChattingUIFragment` 在 LauncherUI 挂载记录

## 2026-12-05 缓解：分组切换过渡遮罩

- 在虚拟分组打开/返回、以及 LauncherUI 恢复（关闭分组页后 1.5 秒内）时，立即在 decorView 顶部加一层与聊天背景色一致的遮罩，等分组页挂载或清理完成后（220~300ms，最长 1.2 秒兜底）再移除。
- 目的：盖住微信先创建再被清理的 `ChattingUIFragment`，避免快速返回/再次点击时露出「非好友」页。
- 该方案只改善观感，**根因未变**（微信先建 ChattingUIFragment，Hchat 只能事后清理）；若仍偶发，继续按上文根因方向处理。

## 2026-12-05 解决：拦截 LauncherUI.startChatting

- 用 DexSQL 在微信 8.0.80 中确认：首页点击会话走 `com.tencent.mm.ui.LauncherUI.startChatting(String, Bundle, boolean)`。
- Hchat 在该方法 `before` 回调中识别虚拟分组：`pendingUserTalkers.add(talker)`、`param.result = null` 跳过微信原生聊天页创建，并直接 `startActivity` 打开 `ConvBoxServiceConversationUI`（带 `Contact_User`）。
- 效果：点击分组不再创建 `ChattingUIFragment`，不会再闪「非好友」页；分组页使用微信原生列表，返回直接回首页。
- 新增日志：`拦截 startChatting: talker=...`、`首页会话点击拦截已安装(startChatting)`。

### 返回重复打开与空白页修复（2026-12-05）

- 现象：拦截 startChatting 打开原生分组页后，微信仍会创建残留 `ChattingUIFragment`；旧的 Fragment 重定向/观察器/Proxy 浮层再次打开分组页，导致返回时又出现分组页，再返回一次出现空白页。
- 修复：`startChatting` 处理过的 talker 记入 `nativeGroupHandledAt`（5 秒窗口），其余路径只执行 `ChattingUIFragment.finish()` / `closeChatting`，不再打开分组页或浮层。
- 设备验证：周边、公司、测试三个分组进入后一次返回直接回微信首页。

### 分组页切后台恢复回首页（2026-12-05）

- 现象：在原生分组页按桌面键切后台，等一会再打开微信会直接停在分组页。
- 处理：模块注册 ActivityLifecycleCallbacks；分组页在没有其他微信页面处于前台时被 stop，标记为“后台停留”；下次该页 resume 时重新标记 talker 并 finish，使其回到微信首页，同时让残留虚拟聊天 Fragment 只被关闭。
- 日志：`分组页进入后台，标记恢复时回首页`、`分组页从后台恢复，回到微信首页`。
- 设备验证：周边/公司分组进入后按桌面键，等待 10 秒再打开微信，直接回到首页。

### 白闪最终结论（2026-12-05，6.7.6-groupfix14）

- 用户反馈“快速切换分组返回首页每次必闪白”，实测截图为整屏浅灰页面：来源是 `removeGroupPage` 里为覆盖关闭动画而加的 500ms 遮罩（颜色 237 灰），并非微信白帧。
- 处理：删除返回路径遮罩；分组页不再切换到 `ConvBoxServiceConversationUI` Activity，改为在 LauncherUI 内自绘显示，返回只移除视图；去掉打开前 `closeChatting`。
- 结果：用户确认“现在没有闪了”；进入分组为纯视图切换，因此没有 Activity 过渡动画（符合预期）。
- 快照：提交 `5b9cb0d`，标签 `snapshot-20261205-groupfix14`。
- 相关提交链：`31e16db`（startChatting 拦截）→ `fffb37b`（返回重复打开）→ `ae1545a`（刷新节流）→ `b9eaa71`（切后台回首页）→ `9b69d56`（延后刷新）→ `d83a5e7` → `934f9fe` → `5b9cb0d`（最终）。
