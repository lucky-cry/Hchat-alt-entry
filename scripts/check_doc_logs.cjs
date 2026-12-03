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

if (missing.length > 0) {
    console.error('文档日志关键字在源码中找不到（可能已重命名/删除）：');
    for (const item of missing) {
        console.error('  - ' + item.token + ' -> 查找: ' + item.probes.join(' / '));
        console.error('    ' + item.line);
    }
    process.exit(1);
}
console.log('文档日志关键字检查通过（' + section.split('\n').filter((l) => l.startsWith('|')).length + ' 行）');
