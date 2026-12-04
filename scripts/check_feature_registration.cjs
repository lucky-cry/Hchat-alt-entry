// 检查功能生命周期边界：hooks/items 下每个 *Feature 类都必须在 FeatureRegistry 注册，且注册项都有对应源码。
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const itemsDir = path.join(root, 'app', 'src', 'main', 'java', 'h', 'Hchat', 'hooks', 'items');
const registryPath = path.join(root, 'app', 'src', 'main', 'java', 'h', 'Hchat', 'hooks', 'core', 'FeatureRegistry.kt');
const registry = fs.readFileSync(registryPath, 'utf8').replaceAll(String.fromCharCode(13), '');

function walk(dir, result = []) {
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
        const full = path.join(dir, entry.name);
        if (entry.isDirectory()) walk(full, result);
        else result.push(full);
    }
    return result;
}

const failures = [];
const featureFiles = walk(itemsDir).filter((file) => file.endsWith('Feature.kt'));
const featureNames = featureFiles.map((file) => path.basename(file, '.kt'));

// 去掉空白后做简单包含匹配，避免正则转义问题。
const compactRegistry = registry.replace(/\s+/g, '');
for (const name of featureNames) {
    const needle = '.register(' + name + '(';
    const count = compactRegistry.split(needle).length - 1;
    if (count === 0) failures.push('功能未注册: ' + name);
    if (count > 1) failures.push('功能重复注册: ' + name + ' ×' + count);
}

const registered = compactRegistry.split('.register(').slice(1).map((chunk) => {
    const end = chunk.indexOf('(');
    return end > 0 ? chunk.slice(0, end) : null;
}).filter((name) => name !== null);
const allSources = walk(path.join(root, 'app', 'src', 'main', 'java'));
for (const name of new Set(registered)) {
    const hasSource = allSources.some((file) => path.basename(file) === name + '.kt' || path.basename(file) === name + '.java');
    if (!hasSource) failures.push('注册了不存在的功能类: ' + name);
}

if (failures.length > 0) {
    console.error('功能注册检查失败：');
    for (const failure of failures) console.error('  - ' + failure);
    process.exit(1);
}
console.log('功能注册检查通过（' + featureNames.length + ' 个 *Feature 类均已注册）');
