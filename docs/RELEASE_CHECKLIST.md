# 正式版发布检查清单

适用于 `.github/workflows/android-single.yml`（maintainer 使用）。原则：**未经维护者明确同意，不得打 tag / 发布正式版**。

## 0. 前置条件

- [ ] 若本次改过 `.github/workflows/*.yml`：做一次工作流语法自检
  - YAML 可解析：`python -c "import yaml; yaml.safe_load(open('.github/workflows/android-single.yml', encoding='utf-8'))"`
  - 所有 `run:` 脚本通过 `bash -n`（例如用 Git Bash 提取后逐个检查）；
  - 注意：这只是语法校验，标签触发的版本/说明逻辑要等真正发版才会执行。

- [ ] 目标 commit 已在 `feat/libxposed-102` 上，工作区干净（`git status --short` 为空）；
- [ ] 本地静态门禁通过：`node scripts/verify_all.cjs --static`（当前 13 项，含架构/DexKit/模块索引/文档/脚本/测试清单/功能注册/设置入口/发布流程/日志索引）；
- [ ] 单元测试通过（用户要求构建时）：`node scripts/verify_all.cjs --gradle`；
- [ ] 若本次改动了微信 Hook：已在目标微信 8.0.80（3220）真机验证核心路径，未验证项写入 `docs/KNOWN_ISSUES.md`；
- [ ] 版本号已确认：**标签名就是发布版本**（CI 不再自增，同名 Release 存在会失败）；
- [ ] 面向用户的提交标题已用 `[功能]` / `[修复]` / `[优化]` / `[体验]` 开头（Release notes 只展示这些；技术提交不展示）；
- [ ] 更新日志（Release notes）只写功能层面：面向用户描述修复/新增，不写类名、方法名、门禁、重构、日志等技术细节。

## 0.5 预览更新内容（可选但推荐）

```sh
node scripts/preview_release_notes.cjs v6.7.0
```

只列出提交标题以 `[功能]/[修复]/[优化]/[体验]` 开头的提交；没有匹配时会显示“稳定性与体验改进”。确认内容面向用户后，再打 tag。

## 1. 打 tag（唯一发布入口）

```sh
git tag vX.Y.Z
git push origin vX.Y.Z
```

- 不要新建 `release/*` 分支；
- tag 必须指向已验证的 commit；tag 已存在时先确认是否重复发布；
- `android-single.yml` 会用 tag 版本构建签名 APK 并创建同名 GitHub Release。

## 2. 观察 CI

- [ ] Actions 中 `android-single` 成功（失败先修，不要改 tag 重发；必要时删除 tag/Release 后重来）；
- [ ] Release 页面出现 `vX.Y.Z`，APK 可下载且大小合理；
- [ ] 记录 APK SHA256，写入 Release 说明或交付信息；
- [ ] 确认签名证书为 `CN=lucky-cry, O=Hchat, C=CN`。

## 3. 交付前自检

- [ ] 从 Release 下载 APK 到测试机安装（覆盖安装测试；如果本地测试包 versionCode 更高，先卸载测试包）；
- [ ] 打开微信 → 设置 → 关于，版本号显示正确；
- [ ] 抽查本次改动对应的功能路径；
- [ ] 检查模块日志无崩溃/关键失败；
- [ ] 需要回滚时：删除 GitHub Release 与远端 tag（`git push origin :refs/tags/vX.Y.Z`），修复合入新版本重新发布。

## 4. 发布后

- [ ] 更新 `docs/KNOWN_ISSUES.md` 中本次修复项状态；
- [ ] 确认 GitHub Release 与标签已创建且资产包含 `Hchat-release-signed.apk`（客户端更新检查只读 GitHub Releases，不再依赖服务端）；
- [ ] 记录本次发布 commit、tag、CI run id 到 `docs/MAINTAINABILITY.md` 的验收记录。

## 常见问题

| 现象 | 处理 |
| --- | --- |
| tag 推上去 CI 没触发 | 检查 tag 名是否匹配 `v[0-9]+.[0-9]+.[0-9]+`，以及工作流 `on.push.tags` 是否被改坏（`node scripts/check_release_workflow.cjs`） |
| 同名 Release 已存在 | 工作流会报错退出；确认是否重复发布，必要时删除旧 Release/tag 后重打 |
| 正式包安装提示降级 | 测试包 versionCode 更高导致；卸载测试包或提升正式版版本号 |
| 用户侧收不到更新提示 | 确认 GitHub Release 标签/APK 资产存在、用户网络可访问 GitHub，且未点“忽略此版本” |
