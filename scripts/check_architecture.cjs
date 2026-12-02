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

// 源码切片测试：读取生产源码并截取片段来编译/断言，改结构就断，属历史遗留。
// 新测试请放 app/src/test（Gradle JUnit/Robolectric）；这里只允许减少。
// 只编译真实文件（不读源码切片）的脚本不算切片测试。
const slicingScripts = [];
const TEST_TOOLING = new Set(['check_architecture.cjs', 'gen_module_map.cjs']);
function readsProductionSource(text) {
    if (!/readFileSync/.test(text)) return false;
    if (/readFileSync\([\s\S]{0,160}?app\/src\/main\/java/.test(text)) return true;
    const vars = [
        ...[...text.matchAll(/(\w+)\s*=\s*['"`]app\/src\/main\/java/g)].map(match => match[1]),
        ...[...text.matchAll(/(\w+)\s*=\s*path\.join\([^\n]*app\/src\/main\/java/g)].map(match => match[1])
    ];
    return vars.some(name => new RegExp('readFileSync\\([\\s\\S]{0,220}?\\b' + name + '\\b').test(text));
}
for (const entry of fs.readdirSync(scriptsDir)) {
    if (!entry.endsWith('.cjs') || TEST_TOOLING.has(entry)) continue;
    if (readsProductionSource(readLines(path.join(scriptsDir, entry)))) {
        slicingScripts.push('scripts/' + entry);
    }
}

const baseline = {
    files: {},
    dexkit: {},
    uiEntry: [],
    pinnedKotlin: [],
    featureAllowlist: [],
    slicingScripts: [],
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
// 文件规模不再作为门禁或拆分依据：只看职责边界，不看行数。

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

for (const rel of slicingScripts) {
    if (!baseline.slicingScripts.includes(rel)) {
        errors.push('新增源码切片测试（请改为 app/src/test 的 Gradle 单元测试）: ' + rel);
    }
}
for (const rel of baseline.slicingScripts) {
    if (!slicingScripts.includes(rel)) {
        warnings.push('基线中的源码切片测试已删除，可更新基线: ' + rel);
    }
}

const totalLines = [...size.values()].reduce((sum, value) => sum + value, 0);
const dexkitTotal = [...dexkit.entries()]
    .filter(([rel]) => !isLocatorFile(rel))
    .reduce((sum, [, calls]) => sum + calls, 0);

if (updateBaseline) {
    const next = {
        generatedAt: new Date().toISOString(),
        dexkit: Object.fromEntries([...dexkit.entries()].filter(([rel]) => !isLocatorFile(rel)).sort()),
        uiEntry: uiEntry.slice().sort(),
        pinnedKotlin: pinnedKotlin.slice().sort(),
        featureAllowlist: notBaseFeature.map(entry => entry.split(' @ ')[0]).sort(),
        slicingScripts: slicingScripts.slice().sort()
    };
    fs.writeFileSync(baselinePath, JSON.stringify(next, null, 2) + '\n');
    console.log('已更新基线: ' + path.relative(root, baselinePath));
}

console.log('源码文件: ' + size.size + '，总行数: ' + totalLines + '（仅统计，不作门禁）');
console.log('DexKit 直调: ' + dexkitTotal);
console.log('UI 入口反向依赖: ' + uiEntry.length + '，版本硬编码脚本: ' + pinnedKotlin.length + '，源码切片测试: ' + slicingScripts.length);
console.log('功能注册: ' + registered.length + '，可解析 featureId: ' + featureIds.size + '，未继承 BaseFeature: ' + notBaseFeature.length);
for (const warning of warnings.slice(0, 40)) console.log('WARN  ' + warning);
for (const error of errors) console.log('ERROR ' + error);
if (errors.length > 0) {
    console.error('\n架构门禁失败：' + errors.length + ' 项');
    process.exit(1);
}
console.log('架构门禁通过');
