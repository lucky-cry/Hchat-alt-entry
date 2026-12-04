// 校验文档里的相对 Markdown 链接都指向真实文件，避免重构后文档链接失效。
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const files = ['README.md', 'AGENTS.md'].concat(fs.readdirSync(path.join(root, 'docs')).filter((name) => name.endsWith('.md')).map((name) => 'docs/' + name));
const failures = [];
for (const rel of files) {
    const full = path.join(root, rel);
    const raw = fs.readFileSync(full, 'utf8').replaceAll('\r\n', '\n');
    const withoutFences = [];
    let inFence = false;
    for (const line of raw.split('\n')) {
        if (line.trim().startsWith('```')) { inFence = !inFence; continue; }
        if (!inFence) withoutFences.push(line);
    }
    const text = withoutFences.join('\n');
    const withoutInlineCode = text.split('`').filter((_, index) => index % 2 === 0).join('');
    const links = [...withoutInlineCode.matchAll(/\]\(([^()\s]+)\)/g)].map((match) => match[1]);
    for (const link of links) {
        if (/^(https?:|#|mailto:)/.test(link)) continue;
        const target = link.replace(/#.*$/, '');
        if (!target) continue;
        if (!fs.existsSync(path.resolve(path.dirname(full), target))) failures.push(rel + ' -> ' + link);
    }
}
// 文档里 direct 引用的 scripts/xxx 必须真实存在（历史脚本请去掉 scripts/ 前缀并注明已删除）。
for (const rel of files) {
    const raw = fs.readFileSync(path.join(root, rel), 'utf8');
    for (const match of raw.matchAll(/scripts\/([A-Za-z0-9_.\/-]+\.(?:cjs|py|sh))/g)) {
        if (!fs.existsSync(path.join(root, 'scripts', match[1]))) {
            failures.push(rel + ' 引用不存在的脚本: scripts/' + match[1]);
        }
    }
}

if (failures.length > 0) {
    console.error('文档相对链接检查失败：');
    for (const failure of failures) console.error('  - ' + failure);
    process.exit(1);
}
console.log('文档相对链接检查通过（' + files.length + ' 个文件）');
