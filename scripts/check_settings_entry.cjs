// 检查设置入口边界：每个 *SettingsProvider 必须能在设置分组或隐藏列表里找到入口，避免“功能已注册但设置页没有入口”。
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const itemsDir = path.join(root, 'app', 'src', 'main', 'java', 'h', 'Hchat', 'hooks', 'items');
const groupsPath = path.join(root, 'app', 'src', 'main', 'java', 'h', 'Hchat', 'ui', 'miuix', 'SettingsGroupsAndRoutes.kt');
const mainPath = path.join(root, 'app', 'src', 'main', 'java', 'h', 'Hchat', 'ui', 'miuix', 'MainSettingsPageMiuix.kt');
const groups = fs.readFileSync(groupsPath, 'utf8');
const main = fs.readFileSync(mainPath, 'utf8');

function walk(dir, result = []) {
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
        const full = path.join(dir, entry.name);
        if (entry.isDirectory()) walk(full, result);
        else result.push(full);
    }
    return result;
}

function parseFeatureId(text) {
    const simple = text.indexOf('SimpleFeatureSettingsProvider(');
    if (simple >= 0) {
        const start = simple + 30;
        let end = start;
        while (end < text.length && text[end] !== ',' && text[end] !== ')') end++;
        return text.slice(start, end).trim();
    }
    const marker = text.indexOf('featureId()');
    if (marker < 0) return null;
    const equals = text.indexOf('=', marker);
    if (equals < 0) return null;
    let end = equals + 1;
    while (end < text.length && ' \t\r\n'.includes(text[end])) end++;
    let value = end;
    while (value < text.length && text[value] !== ';' && text[value] !== '\n') value++;
    return text.slice(end, value).trim().replaceAll(String.fromCharCode(34), "");
}

const failures = [];
const providers = walk(itemsDir).filter((file) => file.endsWith('SettingsProvider.kt'));
for (const file of providers) {
    const text = fs.readFileSync(file, 'utf8');
    if (text.includes('CATEGORY_ENHANCE')) continue;
    const id = parseFeatureId(text);
    const name = path.basename(file, '.kt');
    if (!id) {
        failures.push('无法解析 featureId: ' + name);
        continue;
    }
    const token = id.replaceAll(String.fromCharCode(34), '');
    if (!groups.includes(token) && !main.includes(token)) {
        failures.push('设置入口未分组: ' + name + ' -> ' + token);
    }
}

if (failures.length > 0) {
    console.error('设置入口检查失败：');
    for (const failure of failures) console.error('  - ' + failure);
    process.exit(1);
}
console.log('设置入口检查通过（' + providers.length + ' 个 SettingsProvider 均已分组）');
