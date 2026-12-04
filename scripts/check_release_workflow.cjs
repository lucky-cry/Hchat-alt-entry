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
requireContains('标签触发时版本号直接取标签', 'GITHUB_REF_TYPE');
requireContains('标签触发时版本号直接取标签', 'GITHUB_REF_NAME');
requireContains('更新内容只保留功能层面提交', '(功能|修复|优化|体验)');
requireContains('发布目标指向本次提交', '--target "${GITHUB_SHA}"');
requireNotContains('不要用 release/* 分支触发', 'release/**');

function readDoc(relativePath) {
    return fs.readFileSync(path.join(root, relativePath), 'utf8').replaceAll('\r\n', '\n');
}
const agents = readDoc('AGENTS.md');
const readme = readDoc('README.md');
if (!agents.includes('推送正式版标签')) failures.push('AGENTS.md 未说明推送正式版标签');
if (!agents.includes('不要为每次发布新建或推送 `release/*` 分支')) failures.push('AGENTS.md 未禁止 release/* 分支发布');
if (!readme.includes('git push origin vX.Y.Z')) failures.push('README.md 未说明标签发布命令');
if (!fs.existsSync(path.join(root, 'docs', 'RELEASE_CHECKLIST.md'))) failures.push('缺少 docs/RELEASE_CHECKLIST.md');
if (!agents.includes('docs/RELEASE_CHECKLIST.md')) failures.push('AGENTS.md 未引用发布检查清单');
const checklist = fs.existsSync(path.join(root, 'docs', 'RELEASE_CHECKLIST.md'))
    ? fs.readFileSync(path.join(root, 'docs', 'RELEASE_CHECKLIST.md'), 'utf8')
    : '';
if (!checklist.includes('标签名就是发布版本')) failures.push('RELEASE_CHECKLIST.md 未说明“标签名就是发布版本”');
if (!checklist.includes('[功能]')) failures.push('RELEASE_CHECKLIST.md 未说明更新内容只用 [功能] 前缀');

if (failures.length > 0) {
    console.error('正式版工作流检查失败：');
    for (const failure of failures) console.error('  - ' + failure);
    process.exit(1);
}
console.log('正式版工作流检查通过（标签触发、无 release/* 分支）');
