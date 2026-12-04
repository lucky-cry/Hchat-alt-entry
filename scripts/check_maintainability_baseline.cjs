// 校验 docs/MAINTAINABILITY.md 的基线数字与当前源码/测试清单一致，防止手工统计过期。
const fs = require('node:fs');
const path = require('node:path');
const { spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..');
const doc = fs.readFileSync(path.join(root, 'docs', 'MAINTAINABILITY.md'), 'utf8').replaceAll('\r\n', '\n');
const inventory = fs.readFileSync(path.join(root, 'docs', 'TEST_INVENTORY.md'), 'utf8').replaceAll('\r\n', '\n');

const arch = spawnSync(process.execPath, ['scripts/check_architecture.cjs'], { cwd: root, encoding: 'utf8' });
const scriptsDoc = spawnSync(process.execPath, ['scripts/check_scripts_documented.cjs'], { cwd: root, encoding: 'utf8' });
const archText = (arch.stdout || '') + (arch.stderr || '');
const failures = [];

function pick(text, pattern) {
    const match = text.match(pattern);
    return match ? match[1] : null;
}

const sourceFiles = pick(archText, /源码文件: (\d+)/);
const features = pick(archText, /功能注册: (\d+)/);
const inventoryLine = pick(inventory, /总计：(\d+) 个测试文件，(\d+) 个 `@Test`/);
const totalFiles = inventoryLine ? inventory.match(/总计：(\d+)/)?.[1] : null;
const totalTests = inventory.match(/总计：\d+ 个测试文件，(\d+) 个 `@Test`/)?.[1];
const scriptsDocumented = ((scriptsDoc.stdout || '') + (scriptsDoc.stderr || '')).match(/（(\d+) 个文件均已记录）/)?.[1];

if (!sourceFiles) failures.push('无法从 check_architecture 输出解析源码文件数');
if (sourceFiles && !doc.includes('源码文件: ' + sourceFiles)) failures.push('MAINTAINABILITY 源码文件数不是最新（应为 ' + sourceFiles + '）');
if (features && !doc.includes('功能注册: ' + features)) failures.push('MAINTAINABILITY 功能注册数不是最新（应为 ' + features + '）');
if (totalFiles && !doc.includes('当前 Gradle 测试文件 ' + totalFiles + ' 个')) failures.push('MAINTAINABILITY 测试文件数不是最新（应为 ' + totalFiles + '）');
if (totalTests && !doc.includes('`@Test` ' + totalTests + ' 个')) failures.push('MAINTAINABILITY @Test 数不是最新（应为 ' + totalTests + '）');
if (scriptsDocumented && !doc.includes('脚本清单检查通过（' + scriptsDocumented + ' 个文件均已记录）')) failures.push('MAINTAINABILITY 脚本清单计数不是最新（应为 ' + scriptsDocumented + '）');

if (failures.length > 0) {
    console.error('可维护性基线数字过期：');
    for (const failure of failures) console.error('  - ' + failure);
    console.error('请更新 docs/MAINTAINABILITY.md 后重跑。');
    process.exit(1);
}
console.log('可维护性基线数字一致（源码 ' + sourceFiles + ' 文件 / 功能 ' + features + ' / 测试 ' + totalFiles + ' 文件 / ' + totalTests + ' 用例）');
