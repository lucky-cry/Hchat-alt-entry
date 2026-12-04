// 生成/校验 Gradle 测试清单（app/src/test），避免手写测试列表随新增测试过期。
// 用法：node scripts/gen_test_inventory.cjs [--check]
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const testDir = path.join(root, 'app', 'src', 'test', 'java');
const targetPath = path.join(root, 'docs', 'TEST_INVENTORY.md');
const check = process.argv.includes('--check');

function walk(dir, result = []) {
    if (!fs.existsSync(dir)) return result;
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
        const full = path.join(dir, entry.name);
        if (entry.isDirectory()) walk(full, result);
        else result.push(full);
    }
    return result;
}

const files = walk(testDir).filter((file) => file.endsWith('.kt') || file.endsWith('.java'));
const groups = new Map();
const packageMismatch = [];
let totalTests = 0;
for (const file of files) {
    const text = fs.readFileSync(file, 'utf8');
    const tests = (text.match(/@Test/g) || []).length;
    const packageMatch = text.match(/^\s*package\s+([A-Za-z0-9_.]+)/m);
    const expectedPackage = path.relative(testDir, path.dirname(file)).replaceAll(path.sep, '.');
    if (packageMatch && expectedPackage && packageMatch[1] !== expectedPackage) {
        packageMismatch.push(path.relative(root, file) + ' package=' + packageMatch[1] + ' expected=' + expectedPackage);
    }
    totalTests += tests;
    const relDir = path.relative(testDir, path.dirname(file)).replaceAll(path.sep, '.');
    const key = relDir || '(default package)';
    const current = groups.get(key) || { files: 0, tests: 0 };
    groups.set(key, { files: current.files + 1, tests: current.tests + tests });
}

const rows = [...groups.entries()]
    .sort((a, b) => a[0].localeCompare(b[0]))
    .map(([pkg, stat]) => '| `' + pkg + '` | ' + stat.files + ' | ' + stat.tests + ' |');

const content = [
    '# Gradle 测试清单（自动生成，勿手改）',
    '',
    '本文件由 `node scripts/gen_test_inventory.cjs` 生成；新增/删除测试后运行 `node scripts/gen_test_inventory.cjs` 更新，CI 用 `--check` 校验。',
    '',
    '统计口径：`app/src/test` 下的 `.kt`/`.java` 文件数与 `@Test` 文本出现次数（不执行测试）。',
    '',
    '总计：' + files.length + ' 个测试文件，' + totalTests + ' 个 `@Test`。',
    '',
    '| 包路径 | 文件数 | @Test |',
    '| --- | ---: | ---: |',
    ...rows,
    '',
    '新增测试请放 `app/src/test`（Gradle JUnit/Robolectric），不要新增读生产源码切片的脚本。',
    ''
].join('\n');

if (packageMismatch.length > 0) {
    console.error('测试文件包名与目录不一致：');
    for (const item of packageMismatch) console.error('  - ' + item);
    process.exit(1);
}

if (check) {
    const current = fs.existsSync(targetPath) ? fs.readFileSync(targetPath, 'utf8') : '';
    if (current !== content) {
        console.error('docs/TEST_INVENTORY.md 已过期，请运行 node scripts/gen_test_inventory.cjs');
        process.exit(1);
    }
    console.log('测试清单已是最新: docs/TEST_INVENTORY.md（' + files.length + ' 文件 / ' + totalTests + ' 用例）');
} else {
    fs.writeFileSync(targetPath, content);
    console.log('已生成 docs/TEST_INVENTORY.md（' + files.length + ' 文件 / ' + totalTests + ' 用例）');
}
