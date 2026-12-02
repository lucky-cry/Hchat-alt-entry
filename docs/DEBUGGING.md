# Hchat 排查指南（维护者版）

目标：线上/测试机出问题时，能在 10 分钟内回答三个问题——**功能入口走到没有、卡在哪一层、下一次该改哪个文件**。
这份文档只管"怎么查"，功能怎么写见 [FEATURE_FRAMEWORK.md](FEATURE_FRAMEWORK.md)，规则见 [MAINTAINABILITY.md](MAINTAINABILITY.md)。

## 一、先记住这张分层图

    设置开关  ui/miuix/**（只读写配置）
      │
    功能入口  hooks/items/<feature>/<Xxx>Feature.kt   ← featureId、onFeatureInit/Install/Destroy
      │
    运行逻辑  <Xxx>Runtime / <Xxx>Hooker / <Xxx>Adapter ← 真正挂钩子、处理消息
      │
    定位层    dexkit/locators/<域>Locators.kt 或 hooks/api/**/*Locator(s).kt
      │
    微信内部  DexKit / 反射 / KavaReflector

排查顺序永远是**自下而上定位、自上而下确认**：先看日志里功能入口的 tag，再顺着入口找 Runtime，最后才看定位器。

## 二、四步排查法

1. **确认功能状态**：设置页开关是否打开；功能是否在 `FeatureRegistry` 注册；`featureId` 是否与日志 tag 对上。
2. **找入口日志**：每个功能的 `Feature` 在安装/跳过时应有明确日志（见第三节）。没有入口日志 = 问题在安装链，不在业务代码。
3. **看分支与参数**：关键 Hook 回调必须打印"命中的条件 + 关键 ID"（talker、msgId、itemId、sessionId），从日志判断走了哪个分支。
4. **才轮到定位器**：只有"找不到类/方法"或"微信版本升级后失效"才需要看 `*Locators.kt`；定位器本身应缓存结果且有降级返回。

## 三、日志规范（必须遵守）

- 统一用 `HLog.e("$TAG ...")`，TAG 用 `[Hchat:<功能>]`。
- 每条日志带**唯一事件名**和**可 grep 的关键参数**，例如：

      HLog.e("$TAG removeGroupNow: talker=$talker id=$id result=ok")
      HLog.e("$TAG locateRevoke: version=8.0.80 hit=true ctor=1")

- 关键路径至少三条：**开始** / **命中条件** / **实际结果（成功或失败 + 原因）**。
- 失败分支必须带异常对象：`HLog.e("$TAG hookMenu 失败", throwable)`。
- 不要打整段 JSON 或聊天内容；只打定位需要的 ID 与状态。

### 查 LSPosed 日志

    # 取最新模块日志
    adb shell "su -c 'ls -1t /data/adb/lspd/log | grep modules | head -1'"
    # 按关键字过滤
    adb exec-out su -c "grep -a -E 'removeGroupNow|locateRevoke' /data/adb/lspd/log/<modules日志> | tail -n 100"

先按功能 tag 过滤，再按事件名过滤；两条命令就能缩小到具体文件。

## 四、三类故障的排查路径

### 4.1 功能完全没反应（最常见）

按顺序排除：

1. **开关没生效**：设置页是否写入宿主的 `HchatStorage.preferences(hostContext, ...)`；`BaseFeature.isEnabled` 读取的是否同一个 key。
2. **没安装**：日志里搜该功能 `install`；没有则看 `FeatureManager` 的安装顺序与 `DexReady` 事件是否触发。
3. **装上了但 Hook 没命中**：搜 Hook 点的入口日志；没有则定位器返回 null，转 4.4。
4. **命中了但判断提前返回**：看 Hook 里最早的几个 `return` 条件日志（消息类型、会话、开关）。

### 4.2 功能生效但行为不对

- 先看 Hook 回调日志的参数是否与预期一致（talker/msgId/type）。
- 再看分支：消息类型判断、白名单、免打扰等前置条件最容易误伤。
- 状态类问题（重复、丢失、覆盖）：检查该功能是否只有一个状态所有者；跨线程写入是否有锁和代次判断（见 MAINTAINABILITY 4.2）。
- 时序类问题（打开慢、第一次不生效）：看是不是在 `onFeatureInit` 里做了依赖 `DexReady` 的事。

### 4.3 崩溃 / 异常

1. 从 LSPosed 日志找 `HLog.e` 与堆栈，定位到具体功能包。
2. 单个功能崩溃不应拖垮整条安装链：检查该功能是否在 install 阶段抛出（契约要求只记日志）。
3. 临时禁用该功能复现：设置页关闭后重启微信，确认崩溃消失，缩小范围。

### 4.4 定位失败（微信升级后最常见）

症状：日志出现 `locate*: not found` 或 Hook 点静默不触发。

1. 确认微信版本：目标为 8.0.80 / versionCode 3220；**其他版本一律写"未验证"**。
2. 看对应 `*Locators.kt` 的匹配条件（字符串、方法签名、类名前缀）；用 DexSQL 在当前 APK 上重新确认：

       D:\android-build-tools\dexsql.exe query --input <apk> --sql "SELECT ..."

3. 定位器失败要**降级返回 null 并打日志**，不要抛异常；调用方必须能接受 null。
4. 定位缓存按微信版本 + 类加载器隔离；改定位逻辑后确认缓存 key 会变，避免旧缓存掩盖修复。

## 五、按功能找代码（头部示例）

| 功能 | 入口 | 运行逻辑 | 定位器 | 设置页 |
| --- | --- | --- | --- | --- |
| 会话分组 | `hooks/items/conversationgroup/ConversationGroupFeature.kt` | `ConversationGroupRuntime.kt` | `dexkit/locators/ChatLocators.kt` 等 | `ui/miuix/ConversationGroupMiuixPages.kt` |
| 语音转发保存 | `hooks/items/voiceforward/VoiceForwardFeature.kt` | `VoiceForwardHooker.kt` | `dexkit/locators/VoiceForwardLocators.kt` | `ui/miuix/VoiceForwardMiuixDialog.kt` |
| 消息转发 | `hooks/items/messageforward/MessageForwardFeature.kt` | `MessageForwardHooker.kt` | `hooks/api/**/*Locator(s).kt` | `ui/miuix/MessageForwardMiuixPages.kt` |
| 自定义通知 | `hooks/items/customnotify/CustomNotificationFeature.kt` | `CustomNotificationRuntime.kt` | `dexkit/locators/*` | `ui/miuix/CustomNotificationMiuixPages.kt` |
| 脚本 Agent | `hooks/items/script/agent/ScriptPluginAgentFeature.kt` | `ScriptPluginAgentClient.kt` 等 | `ScriptPluginAgent*Locator(s)` | `ui/miuix/ScriptPluginAgent*.kt` |

找任意功能的入口：

    # 按 featureId 找注册处
    rg "featureId\(\): String = " app/src/main/java/h/Hchat/hooks/items
    # 按设置页找对应功能包
    rg "settingsProvider|FeatureSettingsProvider" app/src/main/java/h/Hchat/ui/miuix | head

## 六、测试与验证入口

| 目的 | 命令 |
| --- | --- |
| 架构门禁（提交前必跑） | `node scripts/check_architecture.cjs` |
| 会话分组父级运行时测试 | `node scripts/run_conversation_group_parent_runtime_tests.cjs <maven缓存目录>` |
| 设备冒烟 | 按"开关 → 触发 → 看日志 → 看结果"四步执行，记录微信版本与设备 |

门禁当前只对**硬规则**失败：DexKit 直调越界、hooks 反向依赖 UI 入口、测试脚本硬编码 Kotlin 版本。
文件行数只作观察提示，**不要为了数字拆文件**。

## 七、修复完成的标准

修复一个 bug 至少留下：

1. 一条关键路径日志（成功或失败），能被上面命令找到；
2. 一个能复现的验证步骤（真机操作路径或测试脚本）；
3. 如果改了定位逻辑，写明"目标微信版本 8.0.80 已验证 / 其他版本未验证"。
