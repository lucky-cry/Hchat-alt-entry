// 检查“使用说明/反馈说明”与调试页真实文案一致，避免文档指到不存在的按钮。
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const helpPath = path.join(root, 'app', 'src', 'main', 'java', 'h', 'Hchat', 'ui', 'miuix', 'HelpMiuixPages.kt');
const debugPath = path.join(root, 'app', 'src', 'main', 'java', 'h', 'Hchat', 'ui', 'miuix', 'CrashReportMiuixPage.kt');
const help = fs.readFileSync(helpPath, 'utf8');
const debug = fs.readFileSync(debugPath, 'utf8');

const failures = [];
function expectContains(label, text, needle) {
    if (!text.includes(needle)) failures.push(label + '（缺少: ' + needle + '）');
}

// 调试页必须真的提供这些入口，帮助文案才能引用它们。
expectContains('调试页缺少日志开关', debug, '输出模块调试日志');
expectContains('调试页缺少分享日志入口', debug, '导出并分享 Hchat 日志');
expectContains('调试页缺少清理配置入口', debug, '清理模块配置');

// 帮助文案必须写明这些真实存在的操作。
expectContains('反馈说明缺少日志开关步骤', help, '输出模块调试日志');
expectContains('反馈说明缺少重启微信步骤', help, '重启微信');
expectContains('反馈说明缺少导出分享步骤', help, '导出并分享 Hchat 日志');
expectContains('使用说明缺少清理模块配置建议', help, '清理模块配置');

// 首次使用帮助必须只弹一次（保存已展示状态）。
expectContains('首次帮助缺少已展示标记', help, 'first_use_help_shown');

if (failures.length > 0) {
    console.error('帮助/反馈文案检查失败：');
    for (const failure of failures) console.error('  - ' + failure);
    process.exit(1);
}
console.log('帮助/反馈文案检查通过（与调试页入口一致）');
