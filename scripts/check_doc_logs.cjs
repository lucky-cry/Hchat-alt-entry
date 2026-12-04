// 校验 docs/DEBUGGING.md「功能级日志」表中的关键字仍能在源码中找到。
// 用途：防止代码重命名/删除日志后文档继续漂移。用法：node scripts/check_doc_logs.cjs
const fs = require('node:fs');
const path = require('node:path');
const { spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..');
const docPath = path.join(root, 'docs/DEBUGGING.md');

const doc = fs.readFileSync(docPath, 'utf8').replaceAll('\r\n', '\n');
const start = doc.indexOf('### 功能级日志（头部功能）');
if (start < 0) {
    console.error('未找到「功能级日志（头部功能）」章节');
    process.exit(1);
}
const end = doc.indexOf('###', start + 5);
const section = end < 0 ? doc.slice(start) : doc.slice(start, end);

// 用 git grep 只在源码目录里找关键字，避免读取整份源码文件（架构门禁把"读生产源码再编译"
// 视为源码切片测试，本脚本只做关键字存在性检查，不属于该类别）。
const grepCache = new Map();
function existsInSource(probe) {
    if (grepCache.has(probe)) return grepCache.get(probe);
    const result = spawnSync(
        'git',
        ['grep', '-F', '-q', '--no-color', '--', probe, 'app/src/main/java/h/Hchat'],
        { cwd: root, stdio: 'ignore' }
    );
    const found = result.status === 0;
    grepCache.set(probe, found);
    return found;
}
const missing = [];

// DEBUGGING 里引用的 [Hchat:*] TAG 必须在自动生成的 docs/LOG_TAGS.md 中存在。
const logTagsDoc = (() => {
    const file = path.join(root, 'docs', 'LOG_TAGS.md');
    return fs.existsSync(file) ? fs.readFileSync(file, 'utf8') : '';
})();
const knownTags = new Set([...logTagsDoc.matchAll(/\`(Hchat:[A-Za-z0-9_]+)\`/g)].map((match) => match[1]));
for (const match of doc.matchAll(/\[(Hchat:[A-Za-z0-9_]+)\]/g)) {
    if (!knownTags.has(match[1])) {
        missing.push({ token: '[' + match[1] + ']', probes: ['docs/LOG_TAGS.md 中无此 TAG'], line: '文档引用了未收录的日志 TAG' });
    }
}
for (const line of section.split('\n')) {
    if (!line.startsWith('|') || !line.includes('`')) continue;
    const eventCell = line.split('|')[2] || '';
    for (const match of eventCell.matchAll(/`([^`]+)`/g)) {
        const token = match[1];
        // 事件名通常写成「事件名: 参数=...」；用冒号前缀或去掉参数后的文本做匹配，
        // 避免把 talker/type/ok 这类通用参数名误判为"文档关键字不存在"。
        const probes = new Set();
        const colon = token.indexOf(':');
        if (colon > 0) probes.add(token.slice(0, colon + 1));
        const cleaned = token
            .replace(/=\.\.\./g, '')
            .replace(/\.\.\./g, '')
            .replace(/=.*$/g, '')
            .trim();
        if (cleaned.length >= 4 && !/[\/、]/.test(token) && !token.includes('=')) probes.add(cleaned);
        for (const part of token.split(/[、|\/]/)) {
            const trimmed = part.trim().replace(/=.*$/g, '').trim();
            if (trimmed.length >= 4) probes.add(trimmed);
        }
        const list = [...probes];
        if (list.length === 0) continue;
        if (!list.some(existsInSource)) {
            missing.push({ token, probes: list, line: line.trim().slice(0, 120) });
        }
    }
}

// 四级章节编号必须从 4.1 连续递增，防止整理文档时把 4.5 放到 4.13 之后。
const sectionNumbers = [];
for (const line of doc.split('\n')) {
    const match = line.match(/^### 4\.(\d+) /);
    if (match) sectionNumbers.push(Number(match[1]));
}
for (let index = 0; index < sectionNumbers.length; index++) {
    if (sectionNumbers[index] !== index + 1) {
        missing.push({
            token: '章节编号顺序',
            probes: ['期望 4.' + (index + 1) + '，实际 4.' + sectionNumbers[index]],
            line: 'docs/DEBUGGING.md 四级章节编号必须从 4.1 连续递增'
        });
        break;
    }
}

if (missing.length > 0) {
    console.error('文档日志关键字在源码中找不到（可能已重命名/删除）：');
    for (const item of missing) {
        console.error('  - ' + item.token + ' -> 查找: ' + item.probes.join(' / '));
        console.error('    ' + item.line);
    }
    process.exit(1);
}
console.log('文档日志关键字检查通过（' + section.split('\n').filter((l) => l.startsWith('|')).length + ' 行）');
