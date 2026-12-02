#!/usr/bin/env node
/**
 * 生成 docs/MODULE_MAP.md：featureId -> 入口 / 运行类 / 设置 Provider / 设置页 / 本包定位器。
 *
 * 用法：
 *   node scripts/gen_module_map.cjs          # 重新生成
 *   node scripts/gen_module_map.cjs --check  # 校验是否最新（CI 用）
 */
const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.resolve(__dirname, '..');
const REGISTRY = path.join(ROOT, 'app/src/main/java/h/Hchat/hooks/core/FeatureRegistry.kt');
const OUT = path.join(ROOT, 'docs/MODULE_MAP.md');
const JAVA_ROOT = path.join(ROOT, 'app/src/main/java');
const UI_ROOT = path.join(JAVA_ROOT, 'h/Hchat/ui/miuix');

function read(file) {
    return fs.readFileSync(file, 'utf8').replace(/\r\n/g, '\n');
}

function listKtFiles(dir) {
    if (!fs.existsSync(dir)) return [];
    return fs.readdirSync(dir)
        .filter(name => name.endsWith('.kt') || name.endsWith('.java'))
        .sort()
        .map(name => path.join(dir, name));
}

function featurePackages() {
    const registry = read(REGISTRY);
    const imports = new Map();
    for (const m of registry.matchAll(/^import\s+([\w.]+)\.(\w+)\s*$/gm)) {
        imports.set(m[2], m[1]);
    }
    const classes = [];
    for (const m of registry.matchAll(/\.register\((\w+)\(\)\)/g)) {
        classes.push(m[1]);
    }
    const result = [];
    for (const cls of classes) {
        const pkg = imports.get(cls);
        if (!pkg) continue;
        const rel = pkg.replace(/\./g, '/');
        const dir = path.join(JAVA_ROOT, rel);
        let entry = null;
        for (const file of listKtFiles(dir)) {
            const base = path.basename(file).replace(/\.(kt|java)$/, '');
            if (base === cls) { entry = file; break; }
        }
        result.push({ cls, pkg, dir, entry });
    }
    return result;
}

function extractString(source, regex) {
    const m = source.match(regex);
    return m ? m[1] : null;
}

function featureMeta(entry) {
    if (!entry || !fs.existsSync(entry)) return { id: '?', name: '?' };
    const source = read(entry);
    let id = extractString(source, /featureId\(\)\s*(?::\s*String\s*)?=\s*"([^"]+)"/);
    if (!id) {
        const constName = extractString(source, /featureId\(\)\s*(?::\s*String\s*)?=\s*([A-Z][A-Z0-9_]*)/);
        if (constName) {
            const idPattern = new RegExp('const val ' + constName + '\\s*=\\s*"([^"]+)"');
            id = extractString(source, idPattern);
        }
    }
    if (!id && entry.endsWith('.java')) {
        id = extractString(source, /featureId\(\)\s*\{[\s\S]{0,200}?return\s+"([^"]+)"/);
    }
    const name = extractString(source, /name\(\)\s*(?::\s*String\s*)?=\s*"([^"]+)"/);
    return { id: id || '?', name: name || '?' };
}

function declaredClasses(files, exclude) {
    const out = [];
    for (const file of files) {
        const base = path.basename(file).replace(/\.(kt|java)$/, '');
        if (exclude.has(base)) continue;
        const source = read(file);
        const m = source.match(/^(?:internal |private |abstract |open |sealed )*(?:class|object)\s+(\w+)/m);
        if (m && /(Runtime|Hooker|Adapter|Feature|Bridge|Projection|Manager)$/.test(m[1])) {
            out.push(base);
        }
    }
    return [...new Set(out)].sort();
}

function settingsProvider(files) {
    for (const file of files) {
        if (!file.endsWith('.kt')) continue;
        const source = read(file);
        if (/:\s*(Simple)?FeatureSettingsProvider\b/.test(source)) {
            return path.basename(file).replace(/\.kt$/, '');
        }
    }
    return null;
}

function packageLocators(files) {
    return files
        .map(file => path.basename(file).replace(/\.(kt|java)$/, ''))
        .filter(name => /Locator/i.test(name))
        .sort();
}

function uiPages(cls, provider, cache) {
    if (!cache.entries) {
        cache.entries = fs.readdirSync(UI_ROOT)
            .filter(name => name.endsWith('.kt'))
            .sort()
            .map(name => ({ name, source: read(path.join(UI_ROOT, name)) }));
    }
    const token = cls.replace(/Feature$/, '');
    const providerToken = provider ? provider.replace(/SettingsProvider$/, '') : '';
    const matches = cache.entries
        .filter(entry => entry.name.includes(token) || (providerToken && providerToken.length > 4 && entry.name.includes(providerToken)))
        .map(entry => entry.name.replace(/\.kt$/, ''));
    return [...new Set(matches)].slice(0, 2);
}

function dexkitLocators(token, cache) {
    if (!cache.files) {
        const dir = path.join(JAVA_ROOT, 'h/Hchat/dexkit/locators');
        cache.files = fs.existsSync(dir)
            ? fs.readdirSync(dir).filter(name => name.endsWith('.kt')).sort()
            : [];
    }
    return cache.files
        .filter(name => name.toLowerCase().includes(token.toLowerCase()))
        .map(name => name.replace(/\.kt$/, ''))
        .slice(0, 2);
}

function build() {
    const uis = {};
    const rows = [];
    for (const item of featurePackages()) {
        const files = listKtFiles(item.dir);
        const meta = featureMeta(item.entry);
        const exclude = new Set([item.cls]);
        const classes = declaredClasses(files.filter(file => file.endsWith('.kt')), exclude);
        const provider = settingsProvider(files);
        const locators = packageLocators(files);
        const pages = uiPages(item.cls, provider, uis);
        const dexLocators = dexkitLocators(item.cls.replace(/Feature$/, ''), uis);
        rows.push({
            id: meta.id,
            name: meta.name,
            entry: item.cls,
            classes: classes.filter(name => name !== provider),
            provider,
            pages,
            locators,
            dexLocators,
        });
    }
    // 不用 localeCompare：不同机器的 locale/ICU 会让中文 id 排序不一致，导致 CI 与本地生成结果不同。
    const cmp = (a, b) => (a < b ? -1 : a > b ? 1 : 0);
    rows.sort((a, b) => cmp(a.id, b.id) || cmp(a.entry, b.entry));

    const lines = [];
    lines.push('# Hchat 模块索引（自动生成）');
    lines.push('');
    lines.push('> 本文件由 `node scripts/gen_module_map.cjs` 生成，**不要手改**；改代码后重新生成并一起提交。');
    lines.push('> 用途：从现象（设置项/日志 tag/功能名）快速定位到入口类与设置页，排查流程见 [DEBUGGING.md](DEBUGGING.md)。');
    lines.push('');
    lines.push('| featureId | 名称 | 入口 Feature | 运行/支撑类 | 设置 Provider | 设置页 | 本包/域定位器 |');
    lines.push('| --- | --- | --- | --- | --- | --- | --- |');
    for (const row of rows) {
        const cells = [
            '`' + row.id + '`',
            row.name,
            '`' + row.entry + '`',
            row.classes.length ? row.classes.map(name => '`' + name + '`').join('<br>') : '',
            row.provider ? '`' + row.provider + '`' : '',
            row.pages.length ? row.pages.map(name => '`' + name + '`').join('<br>') : '',
            [...new Set([...row.locators, ...row.dexLocators])].map(name => '`' + name + '`').join('<br>'),
        ];
        lines.push('| ' + cells.join(' | ') + ' |');
    }
    lines.push('');
    lines.push('共 `' + rows.length + '` 个注册功能。跨功能共用定位器在 `app/src/main/java/h/Hchat/dexkit/locators/`，按域命名，不在本表逐条列出。');
    lines.push('');
    return lines.join('\n');
}

const content = build();
if (process.argv.includes('--check')) {
    const current = fs.existsSync(OUT) ? read(OUT) : '';
    if (current !== content) {
        console.error('docs/MODULE_MAP.md 不是最新，请运行: node scripts/gen_module_map.cjs');
        process.exit(1);
    }
    console.log('模块索引已是最新: docs/MODULE_MAP.md');
} else {
    fs.writeFileSync(OUT, content);
    console.log('已生成 docs/MODULE_MAP.md（' + content.split('\n').length + ' 行）');
}
