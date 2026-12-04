// 生成/校验日志 TAG 索引：从源码里的 `[Hchat:*]` 字面量反查功能/文件，便于按日志排查。
// 用法：node scripts/gen_log_tags.cjs [--check]
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const sourceDir = path.join(root, 'app', 'src', 'main', 'java');
const targetPath = path.join(root, 'docs', 'LOG_TAGS.md');
const check = process.argv.includes('--check');

function walk(dir, result = []) {
    if (!fs.existsSync(dir)) return result;
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
        const full = path.join(dir, entry.name);
        if (entry.isDirectory()) walk(full, result);
        else if (entry.name.endsWith('.kt') || entry.name.endsWith('.java')) result.push(full);
    }
    return result;
}

const tags = new Map();
function addTag(tag, file) {
    const current = tags.get(tag) || new Set();
    current.add(path.relative(root, file).replaceAll(path.sep, '/'));
    tags.set(tag, current);
}
for (const file of walk(sourceDir)) {
    const text = fs.readFileSync(file, 'utf8');
    for (const match of text.matchAll(/\[Hchat:[A-Za-z0-9_]+\]/g)) {
        addTag(match[0].slice(1, -1), file);
    }
    // BaseFeature/HLog 的日志前缀是运行时拼的 Hchat:<featureId>；
    // 用 Feature 里的 const val ID 补全这类动态 TAG，便于按日志反查功能。
    if (file.endsWith('Feature.kt')) {
        for (const match of text.matchAll(/const val ID = "([a-z0-9_]+)"/g)) {
            addTag('Hchat:' + match[1], file);
        }
    }
}

// 每个已注册 Feature 的 ID 都必须能在索引里按 `Hchat:<id>` 查到，避免动态 TAG 漏登记。
const registryPath = path.join(root, 'app', 'src', 'main', 'java', 'h', 'Hchat', 'hooks', 'core', 'FeatureRegistry.kt');
const registryText = fs.existsSync(registryPath) ? fs.readFileSync(registryPath, 'utf8') : '';
const registeredNames = [...registryText.matchAll(/\.register\(\s*([A-Za-z0-9_]+)\(/g)].map((match) => match[1]);
const allSourceFiles = walk(sourceDir);
const missingFeatureTags = [];
for (const name of new Set(registeredNames)) {
    const file = allSourceFiles.find((candidate) => path.basename(candidate) === name + '.kt' || path.basename(candidate) === name + '.java');
    if (!file) continue;
    const text = fs.readFileSync(file, 'utf8');
    const id = text.match(/const val ID = "([a-z0-9_]+)"/)?.[1];
    if (id && !tags.has('Hchat:' + id)) missingFeatureTags.push(name + ' -> Hchat:' + id);
}
if (missingFeatureTags.length > 0) {
    console.error('以下已注册功能的日志 TAG 未进入索引：');
    for (const item of missingFeatureTags) console.error('  - ' + item);
    process.exit(1);
}

const rows = [...tags.entries()]
    .sort((a, b) => a[0].localeCompare(b[0]))
    .map(([tag, files]) => '| `' + tag + '` | ' + files.size + ' | ' + [...files].sort().slice(0, 3).join('<br>') + (files.size > 3 ? ' …' : '') + ' |');

const content = [
    '# 日志 TAG 索引（自动生成，勿手改）',
    '',
    '本文件由 `node scripts/gen_log_tags.cjs` 生成；新增/修改 `[Hchat:*]` 日志前缀后运行脚本更新，CI 用 `--check` 校验。',
    '',
    '共 ' + tags.size + ' 个 TAG。按 TAG 可定位到对应功能源码；功能入口/设置页见 `docs/MODULE_MAP.md`，排查路径见 `docs/DEBUGGING.md`。',
    '',
    '| TAG | 文件数 | 主要文件 |',
    '| --- | ---: | --- |',
    ...rows,
    ''
].join('\n');

if (check) {
    const current = fs.existsSync(targetPath) ? fs.readFileSync(targetPath, 'utf8') : '';
    if (current !== content) {
        console.error('docs/LOG_TAGS.md 已过期，请运行 node scripts/gen_log_tags.cjs');
        process.exit(1);
    }
    console.log('日志 TAG 索引已是最新: docs/LOG_TAGS.md（' + tags.size + ' 个 TAG）');
} else {
    fs.writeFileSync(targetPath, content);
    console.log('已生成 docs/LOG_TAGS.md（' + tags.size + ' 个 TAG）');
}
