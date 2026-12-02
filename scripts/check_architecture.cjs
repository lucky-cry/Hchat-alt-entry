#!/usr/bin/env node
// 架构门禁：文件规模、DexKit 直调、UI 入口反向依赖、测试脚本版本硬编码。
// 用法：node scripts/check_architecture.cjs [--update-baseline]
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const baselinePath = path.join(root, 'scripts', 'architecture-baseline.json');
const updateBaseline = process.argv.includes('--update-baseline');

function walk(directory, result = []) {
    for (const entry of fs.readdirSync(directory, { withFileTypes: true })) {
        const full = path.join(directory, entry.name);
        if (entry.isDirectory()) walk(full, result);
        else if (/\.(kt|java)$/.test(entry.name)) result.push(full);
    }
    return result;
}

// 第三方 vendored 代码（BeanShell）不参与自有代码的规模门禁。
function isVendored(rel) {
    return rel.startsWith('app/src/main/java/bsh/');
}

function relative(file) {
    return path.relative(root, file).split(path.sep).join('/');
}

function readLines(file) {
    return fs.readFileSync(file, 'utf8').replaceAll('\r\n', '\n');
}

const sources = walk(path.join(root, 'app/src/main/java'));
const size = new Map();
const dexkit = new Map();
const uiEntry = [];
for (const file of sources) {
    const text = readLines(file);
    const rel = relative(file);
    if (isVendored(rel)) continue;
    const lines = text.split('\n').length;
    size.set(rel, lines);
    const calls = (text.match(/dexKitBridge\(\)\.findMethod\(/g) || []).length;
    if (calls > 0) dexkit.set(rel, calls);
    if (rel.startsWith('app/src/main/java/h/Hchat/hooks/items/')) {
        for (const line of text.split('\n')) {
            const trimmed = line.trim();
            if (!trimmed.startsWith('import h.Hchat.ui.')) continue;
            if (/import h\.Hchat\.ui\.miuix\.MiuixSettingsPage$/.test(trimmed) ||
                /import h\.Hchat\.ui\.SettingsUI$/.test(trimmed) ||
                /MiuixPage(s)?\.?[A-Za-z]*$/.test(trimmed)) {
                uiEntry.push(rel + ' -> ' + trimmed);
                break;
            }
        }
    }
}

const pinnedKotlin = [];
const scriptsDir = path.join(root, 'scripts');
for (const entry of fs.readdirSync(scriptsDir)) {
    if (!entry.endsWith('.cjs')) continue;
    const text = readLines(path.join(scriptsDir, entry));
    if (/jar\('org\.jetbrains\.kotlin'[^\n]*'2\.4\.0'/.test(text) ||
        /jar\('org\.jetbrains\.kotlin'[^\n]*'2\.3\./.test(text)) {
        pinnedKotlin.push('scripts/' + entry);
    }
}

const baseline = {
    files: {},
    dexkit: {},
    uiEntry: [],
    pinnedKotlin: [],
    featureAllowlist: [],
    ...(fs.existsSync(baselinePath) ? JSON.parse(readLines(baselinePath)) : {})
};

const errors = [];
const warnings = [];

// 功能注册审计：必须继承 BaseFeature（生命周期清理受保护），featureId 不得重复。
const registryText = readLines(path.join(root, 'app/src/main/java/h/Hchat/hooks/core/FeatureRegistry.kt'));
const registered = [...registryText.matchAll(/\.register\((\w+)\(\)\)/g)].map(match => match[1]);
const classIndex = new Map();
for (const file of sources) {
    const rel = relative(file);
    const text = readLines(file);
    for (const match of text.matchAll(/\b(?:class|object)\s+(\w+)/g)) {
        if (!classIndex.has(match[1])) classIndex.set(match[1], { rel, text });
    }
}
const featureIds = new Map();
const notBaseFeature = [];
for (const name of registered) {
    const entry = classIndex.get(name);
    if (!entry) {
        errors.push('FeatureRegistry 注册了找不到的类: ' + name);
        continue;
    }
    const declaration = entry.text.match(new RegExp('(?:class|object)\\s+' + name + '\\b[^\\n]*'));
    if (!declaration || !/:\s*BaseFeature/.test(declaration[0])) {
        notBaseFeature.push(name + ' @ ' + entry.rel);
    }
    const idMatch = entry.text.match(/override fun featureId\(\)[^\n]*?=\s*([\w"]+)/);
    let id = null;
    if (idMatch) {
        if (idMatch[1].startsWith('"')) id = idMatch[1].slice(1, -1);
        else {
            const constant = entry.text.match(new RegExp('const val ' + idMatch[1] + '\\s*=\\s*"([^"]+)"'));
            if (constant) id = constant[1];
        }
    }
    if (id == null) continue;
    if (featureIds.has(id)) {
        errors.push('featureId 重复: ' + id + ' (' + featureIds.get(id) + ', ' + name + ')');
    } else {
        featureIds.set(id, name);
    }
}
for (const entry of notBaseFeature) {
    const name = entry.split(' @ ')[0];
    if (!baseline.featureAllowlist.includes(name)) {
        errors.push('功能未继承 BaseFeature，生命周期清理不受保护: ' + entry);
    }
}
const MAX_HARD = 2000;
const MAX_WATCH = 1500;
const NEW_FILE_LIMIT = 1200;
const GROWTH_TOLERANCE = 25;

for (const [rel, lines] of size) {
    const known = baseline.files[rel];
    if (known === undefined) {
        if (lines > NEW_FILE_LIMIT) errors.push('新增超大文件（' + lines + ' 行 > ' + NEW_FILE_LIMIT + '）: ' + rel);
        else if (lines > MAX_WATCH) warnings.push('新增文件偏大（' + lines + ' 行）: ' + rel);
        continue;
    }
    if (lines > known + GROWTH_TOLERANCE) {
        errors.push('文件继续变长（' + known + ' -> ' + lines + '）: ' + rel);
    } else if (lines > MAX_HARD) {
        warnings.push('超大文件待拆分（' + lines + ' 行）: ' + rel);
    } else if (lines > MAX_WATCH) {
        warnings.push('大文件（' + lines + ' 行）: ' + rel);
    }
}

const isLocatorFile = rel =>
    rel.startsWith('app/src/main/java/h/Hchat/dexkit/') ||
    /^app\/src\/main\/java\/h\/Hchat\/hooks\/api\/.*Locators?\.kt$/.test(rel) ||
    /^app\/src\/main\/java\/h\/Hchat\/hooks\/items\/.*Locators?\.kt$/.test(rel);

for (const [rel, calls] of dexkit) {
    if (isLocatorFile(rel)) continue;
    const allowed = baseline.dexkit[rel] || 0;
    if (calls > allowed) {
        errors.push('DexKit 直调增加（' + allowed + ' -> ' + calls + '），请走定位层: ' + rel);
    }
}

for (const entry of uiEntry) {
    if (!baseline.uiEntry.includes(entry)) {
        errors.push('hooks 反向依赖 UI 入口: ' + entry);
    }
}

for (const rel of pinnedKotlin) {
    if (!baseline.pinnedKotlin.includes(rel)) {
        errors.push('测试脚本硬编码 Kotlin 版本，请用 scripts/lib/kotlin_test_env.cjs: ' + rel);
    }
}

const totalLines = [...size.values()].reduce((sum, value) => sum + value, 0);
const above2000 = [...size.values()].filter(value => value > MAX_HARD).length;
const above1500 = [...size.values()].filter(value => value > MAX_WATCH).length;
const dexkitTotal = [...dexkit.entries()]
    .filter(([rel]) => !isLocatorFile(rel))
    .reduce((sum, [, calls]) => sum + calls, 0);

if (updateBaseline) {
    const next = {
        generatedAt: new Date().toISOString(),
        files: Object.fromEntries([...size.entries()].filter(([, lines]) => lines > NEW_FILE_LIMIT).sort()),
        dexkit: Object.fromEntries([...dexkit.entries()].filter(([rel]) => !isLocatorFile(rel)).sort()),
        uiEntry: uiEntry.slice().sort(),
        pinnedKotlin: pinnedKotlin.slice().sort(),
        featureAllowlist: notBaseFeature.map(entry => entry.split(' @ ')[0]).sort()
    };
    fs.writeFileSync(baselinePath, JSON.stringify(next, null, 2) + '\n');
    console.log('已更新基线: ' + path.relative(root, baselinePath));
}

console.log('源码文件: ' + size.size + '，总行数: ' + totalLines);
console.log('>2000 行: ' + above2000 + '，>1500 行: ' + above1500 + '，DexKit 直调: ' + dexkitTotal);
console.log('UI 入口反向依赖: ' + uiEntry.length + '，版本硬编码脚本: ' + pinnedKotlin.length);
console.log('功能注册: ' + registered.length + '，可解析 featureId: ' + featureIds.size + '，未继承 BaseFeature: ' + notBaseFeature.length);
for (const warning of warnings.slice(0, 40)) console.log('WARN  ' + warning);
for (const error of errors) console.log('ERROR ' + error);
if (errors.length > 0) {
    console.error('\n架构门禁失败：' + errors.length + ' 项');
    process.exit(1);
}
console.log('架构门禁通过');
