#!/usr/bin/env node
// 死代码启发式审计：找出"同文件内只出现一次"的 private fun/val/var 声明。
// 只提示不修改；反射/序列化字段、跨文件 internal 不在此列，需人工确认后再删。
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..');
const sourceRoot = path.join(root, 'app/src/main/java/h/Hchat');
const files = [];
(function walk(dir) {
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
        const full = path.join(dir, entry.name);
        if (entry.isDirectory()) walk(full);
        else if (entry.name.endsWith('.kt')) files.push(full);
    }
})(sourceRoot);

// 只认真正的声明：fun 后跟 '('，val/var 后跟 ':' 或 '='；避免把 `private Class<...>` 之类的类型写成名字。
const declPattern = /private (fun|val|var) ([A-Za-z_][A-Za-z0-9_]*)\s*\(|private (?:val|var) ([A-Za-z_][A-Za-z0-9_]*)\s*[:=]/g;
const findings = [];
for (const file of files) {
    const text = fs.readFileSync(file, 'utf8').replaceAll('\r\n', '\n');
    const names = new Set();
    for (const match of text.matchAll(declPattern)) names.add(match[2] || match[3]);
    for (const name of names) {
        const count = (text.match(new RegExp('\\b' + name + '\\b', 'g')) || []).length;
        if (count <= 1) {
            findings.push({ file: path.relative(root, file), name });
        }
    }
}

findings.sort((left, right) => left.file.localeCompare(right.file) || left.name.localeCompare(right.name));
for (const item of findings) {
    console.log(item.file + ': private ' + item.name);
}
console.log('\n共 ' + findings.length + ' 个疑似未使用的 private 声明（仅提示，删除前请人工确认反射/序列化用途）');
