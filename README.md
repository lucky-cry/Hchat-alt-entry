# Hchat alt-entry

Hchat 是面向已解锁 Android 设备、LSPosed 和微信的功能扩展模块。当前主线适配微信 8.0.80（versionCode 3220，arm64-v8a），开发分支为 `feat/libxposed-102`。

## 给新贡献者

不熟悉 Android、Hook 或 GitHub 也可以从这份教程开始：

**[AI Coding 完整教程：Termux + Codex + DexClub MCP + Hchat](docs/AI_CODING_TUTORIAL.md)**

贡献流程、PR 规范和安全要求已合并到 **[AI Coding 完整教程](docs/AI_CODING_TUTORIAL.md)**。

## 目录速览

```text
app/src/main/java/h/Hchat/
├── hooks/api/       可复用的微信 API
├── hooks/items/     各个独立功能
├── hooks/core/      功能注册、Hook 注册和调度
├── dexkit/          DexKit 定位与缓存
├── event/           模块内部事件
├── ui/              设置页面和 Miuix UI
└── utils/           反射、日志和通用工具

app/src/main/java/bsh/       BeanShell 脚本引擎
app/src/main/jniLibs/        ARM 32/64 位 native 库
app/libs/                    项目需要的本地 AAR
docs/                        功能、API、Agent 和开发文档
skills/                      Codex skill 源码
.github/workflows/           GitHub Actions 构建流程
server/plugin-market/        在线插件市场后端
```

## 快速开始

```sh
git clone --branch feat/libxposed-102 --single-branch \
  https://github.com/lucky-cry/Hchat-alt-entry.git
cd Hchat-alt-entry
git status --short --branch
```

开始改代码前先阅读：

1. `AGENTS.md`
2. `docs/AI_CODING_TUTORIAL.md`
3. `docs/FEATURE_FRAMEWORK.md`
4. `docs/DEBUGGING.md`（功能日志与排查路径）
5. `docs/MAINTAINABILITY.md`（可维护性契约、门禁与回归）
6. `docs/LOG_TAGS.md`（日志 TAG → 源码索引，按日志排查）
7. `docs/KNOWN_ISSUES.md`（当前未完成/待验证事项）
8. `docs/WECHAT_APIS.md` 或 `docs/SCRIPT_PLUGIN_API.md`

## 工作流约定（维护者）

- **本地优先**：默认只在本地修改并本地提交，不自动 push、不自动触发 GitHub Actions、不自动打包；需要推送/打包时由维护者明确发起。
- 推送前本地至少跑 `node scripts/verify_all.cjs`（16 项静态/切片检查），并按需跑 `node scripts/verify_all.cjs --gradle`；只想跑不编译的静态门禁时用 `node scripts/verify_all.cjs --static`。单项命令见 `docs/MAINTAINABILITY.md` 的门禁清单。
- 正式版通过 **推送标签** 触发：在确认的提交上 `git tag vX.Y.Z && git push origin vX.Y.Z`；**标签名就是发布版本**（CI 不再加一，同名 Release 已存在会失败），更新内容只展示 `[功能]/[修复]/[优化]/[体验]` 开头的提交；不要为每次发布新建 `release/*` 分支。

## 构建

仓库当前使用 Gradle Wrapper 9.7.1、Android Gradle Plugin 9.4.1、Kotlin 2.4.20、Compose 1.12.0、JDK 21 编译源码；当前 `compileSdk` 和 `targetSdk` 是 37，`minSdk` 是 27。

正式版发布流程见 `docs/RELEASE_CHECKLIST.md`（标签触发、发布前后检查）。正式 Release 默认开启 R8 和资源压缩。新贡献者没有项目签名证书时，应先做编译检查或使用自己的测试签名；更换证书生成的 APK 不能保证覆盖安装维护者发布的版本。

构建命令、无 R8 测试、签名和 GitHub Actions 说明全部写在 [AI Coding 完整教程](docs/AI_CODING_TUTORIAL.md) 中。

## 脚本插件

脚本插件运行在微信的 `Hchat/脚本插件/` 目录中。完整公开接口见：

- `docs/SCRIPT_PLUGIN_API.md`
- `app/src/main/assets/script_plugin_agent_guide.md`

脚本插件默认不要自动启用；需要 Hook 微信混淆类时，必须先获得当前版本的逆向证据。

## 使用说明与反馈

- 模块内：设置 → 关于 → 「使用说明与反馈」；首次同意使用协议后也会自动弹出一次。
- **从其他 Hchat 模块切换过来**：先关闭旧模块注入的功能（或卸载旧模块）并重启微信；如果出现卡顿、界面错乱、功能重复或设置不生效，到「设置 → 调试 → 清理模块配置」清理后重启微信（会删除 Hchat 配置、缓存和日志，不可恢复）。
- **反馈问题**：
  1. 设置 → 调试 → 打开「输出模块调试日志」；
  2. 重启微信；
  3. 按原步骤复现问题；
  4. 回到 设置 → 调试 →「导出并分享 Hchat 日志」；
  5. 把日志和复现步骤、期望结果、实际结果、微信版本、Hchat 版本一起提供。
- 日志排查入口见 `docs/DEBUGGING.md`；开启日志后可用 `adb` 或应用内导出查看 `[Hchat:*]` 关键字。

## 安全提醒

本项目会加载 Xposed Hook、脚本和部分 native 代码。只安装可信 APK、脚本和 `.so`；不要把微信聊天数据库、账号凭据、服务器密码、签名证书或 API key 发给 AI、贴到 Issue 或提交到 Git。
