// 校验 docs/SCRIPTS.md 覆盖 scripts/ 下所有文件：新增/删除脚本必须同步文档。
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const scriptsDir = path.join(root, 'scripts');
const docPath = path.join(root, 'docs', 'SCRIPTS.md');
const doc = fs.readFileSync(docPath, 'utf8');

const files = fs.readdirSync(scriptsDir).filter((name) => fs.statSync(path.join(scriptsDir, name)).isFile());
const failures = [];
for (const name of files) {
    if (!doc.includes('`scripts/' + name + '`')) failures.push('docs/SCRIPTS.md 未记录: ' + name);
}

const documented = [...doc.matchAll(/`scripts\/([^`]+)`/g)].map((match) => match[1]);
for (const name of documented) {
    if (name.includes('*') || name.includes('<')) continue; // 通配/占位写法不算具体脚本
    if (!files.includes(name)) failures.push('docs/SCRIPTS.md 记录了不存在的脚本: ' + name);
}

if (failures.length > 0) {
    console.error('脚本清单检查失败：');
    for (const failure of failures) console.error('  - ' + failure);
    process.exit(1);
}
console.log('脚本清单检查通过（' + files.length + ' 个文件均已记录）');
