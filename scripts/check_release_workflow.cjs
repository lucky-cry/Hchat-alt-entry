// 检查正式版工作流仍通过推送 vX.Y.Z 标签触发，防止退回“每次发版新建 release/* 分支”的旧做法。
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const workflowPath = path.join(root, '.github', 'workflows', 'android-single.yml');
const raw = fs.readFileSync(workflowPath, 'utf8').replaceAll('\r\n', '\n');
// 注释里可以解释“不要用 release/* 分支”，只看实际生效的行。
const text = raw
    .split('\n')
    .filter((line) => !line.trim().startsWith('#'))
    .join('\n');

const failures = [];
function requireContains(label, needle) {
    if (!text.includes(needle)) failures.push(label + '（缺少: ' + needle + '）');
}
function requireNotContains(label, needle) {
    if (text.includes(needle)) failures.push(label + '（不应出现: ' + needle + '）');
}

requireContains('保留 workflow_dispatch 手动触发', 'workflow_dispatch:');
requireContains('push 触发块', 'push:');
requireContains('按标签触发', 'tags:');
requireContains('标签版本规则', "v[0-9]+.[0-9]+.[0-9]+");
requireContains('发布目标指向本次提交', '--target "${GITHUB_SHA}"');
requireNotContains('不要用 release/* 分支触发', 'release/**');

if (failures.length > 0) {
    console.error('正式版工作流检查失败：');
    for (const failure of failures) console.error('  - ' + failure);
    process.exit(1);
}
console.log('正式版工作流检查通过（标签触发、无 release/* 分支）');
