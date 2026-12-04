// 一键跑完可维护性回归基线：门禁、模块索引、文档日志、文档链接、正式版工作流、帮助文案、功能注册、设置入口、脚本清单、测试清单、基线数字、日志TAG、死代码、三个切片脚本；可选 Gradle 单测。
// 用法：
//   node scripts/verify_all.cjs             # 快速检查（不含 Gradle）
//   node scripts/verify_all.cjs --static    # 只跑不编译的静态门禁
//   node scripts/verify_all.cjs --gradle    # 额外跑 :app:testDebugUnitTest
// Gradle 命令可用 GRADLE_BIN 指定（例如 Windows 的 gradle.bat）。
const { spawnSync } = require('node:child_process');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const withGradle = process.argv.includes('--gradle');
const staticOnly = process.argv.includes('--static');
const STATIC_STEP_NAMES = new Set([
    '架构门禁', '模块索引最新', '文档日志关键字', '文档相对链接', '正式版工作流', '帮助/反馈文案', '功能注册边界', '设置入口分组', '脚本清单文档', '测试清单最新', '基线数字一致', '日志TAG索引最新', '死代码审计'
]);
const node = process.execPath;

const steps = [
    ['架构门禁', node, ['scripts/check_architecture.cjs']],
    ['模块索引最新', node, ['scripts/gen_module_map.cjs', '--check']],
    ['文档日志关键字', node, ['scripts/check_doc_logs.cjs']],
    ['文档相对链接', node, ['scripts/check_doc_links.cjs']],
    ['正式版工作流', node, ['scripts/check_release_workflow.cjs']],
    ['帮助/反馈文案', node, ['scripts/check_help_texts.cjs']],
    ['功能注册边界', node, ['scripts/check_feature_registration.cjs']],
    ['设置入口分组', node, ['scripts/check_settings_entry.cjs']],
    ['脚本清单文档', node, ['scripts/check_scripts_documented.cjs']],
    ['测试清单最新', node, ['scripts/gen_test_inventory.cjs', '--check']],
    ['基线数字一致', node, ['scripts/check_maintainability_baseline.cjs']],
    ['日志TAG索引最新', node, ['scripts/gen_log_tags.cjs', '--check']],
    ['死代码审计', node, ['scripts/audit_dead_code.cjs']],
];

if (!staticOnly) {
    // 切片脚本会编译源码片段；--static 模式下跳过。
    steps.push(['分组父级切片', node, ['scripts/run_conversation_group_parent_runtime_tests.cjs']]);
    steps.push(['标签生命周期切片', node, ['scripts/run_conversation_tabs_lifecycle_tests.cjs']]);
    steps.push(['SNS 视频定位切片', node, ['scripts/run_sns_video_locator_runtime_tests.cjs']]);
}

if (withGradle) {
    const gradle = process.env.GRADLE_BIN || (process.platform === 'win32' ? 'gradlew.bat' : './gradlew');
    steps.push(['Gradle 单测', gradle, [':app:testDebugUnitTest', '--console=plain']]);
}

function javacAvailable() {
    const result = spawnSync(process.env.JAVAC || 'javac', ['-version'], { stdio: 'ignore' });
    return !result.error && result.status === 0;
}

if (!javacAvailable()) {
    console.warn('WARN 未检测到 javac：切片脚本需要 JDK，请设置 JAVA_HOME/PATH（或 JAVA/JAVAC）。');
}

const results = [];
const selected = staticOnly ? steps.filter(([name]) => STATIC_STEP_NAMES.has(name)) : steps;
for (const [name, command, args] of selected) {
    process.stdout.write('\n===== ' + name + ' =====\n');
    const result = spawnSync(command, args, { cwd: root, stdio: 'inherit', env: process.env });
    const ok = !result.error && result.status === 0;
    results.push({ name, ok, status: result.status, error: result.error ? String(result.error.message) : '' });
}

console.log('\n===== 回归汇总 =====');
for (const item of results) {
    console.log((item.ok ? 'PASS ' : 'FAIL ') + item.name + (item.ok ? '' : ' (' + (item.error || 'exit=' + item.status) + ')'));
}
const failed = results.filter((item) => !item.ok);
if (failed.length > 0) {
    console.error('\n有 ' + failed.length + ' 项回归失败');
    process.exit(1);
}
console.log('全部回归通过（' + results.length + ' 项）');
