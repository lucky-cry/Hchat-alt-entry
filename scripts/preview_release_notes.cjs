// 预览下一次正式版的更新内容（只保留功能层面提交），用于发版前检查。
// 用法：node scripts/preview_release_notes.cjs [上一个版本 tag，默认取 v6.7.0 之后]
const { spawnSync } = require('node:child_process');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const explicit = process.argv[2];

function git(args) {
    const result = spawnSync('git', args, { cwd: root, encoding: 'utf8' });
    return (result.stdout || '').replaceAll('\r\n', '\n').trim();
}

let base = explicit;
if (!base) {
    // 默认取当前 HEAD 可达的最新版本 tag。
    base = git(['tag', '--merged', 'HEAD', '--list', 'v*', '--sort=-v:refname']).split('\n').find(Boolean) || '';
}
if (!base) {
    console.error('未找到可用的上一个版本 tag，请显式传入，例如 v6.7.0');
    process.exit(1);
}

const raw = git(['log', base + '..HEAD', '--pretty=format:%s']).split('\n').filter(Boolean);
const functional = raw.filter((line) => /^\[(功能|修复|优化|体验)\]/.test(line));
console.log('上一个版本: ' + base);
console.log('提交数: ' + raw.length + '，其中功能层面提交: ' + functional.length);
console.log('');
if (functional.length === 0) {
    console.log('（没有带 [功能]/[修复]/[优化]/[体验] 前缀的提交，发版说明将显示“稳定性与体验改进”）');
} else {
    for (const line of functional) console.log('- ' + line.replace(/^\[[^\]]+\]\s*/, ''));
}
