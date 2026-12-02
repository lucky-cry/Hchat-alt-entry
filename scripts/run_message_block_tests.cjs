// Compile production message-block selection helpers with real JSON, without Gradle.
// 函数已从巨型设置页拆分到 MessageBlockRulesSupport/ContactLoadSupport，本脚本直接编译这两个真实文件，
// 只按函数边界截取需要的片段，避免依赖页面内部结构。
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const { spawnSync } = require('node:child_process');
const env = require('./lib/kotlin_test_env.cjs');

const root = env.root;
const output = fs.mkdtempSync(path.join(os.tmpdir(), 'hchat-message-block-tests-'));
const artifact = path.join(output, 'rules.jar');
const java = process.env.JAVA || 'java';
const classpath = env.kotlinClasspath();
const stdlib = classpath.stdlib;
const compiler = classpath.compiler;
const json = env.jsonJar();
function run(args) {
    const result = spawnSync(java, args, { cwd: root, encoding: 'utf8', timeout: 60000 });
    process.stdout.write(result.stdout || '');
    process.stderr.write(result.stderr || '');
    if (result.error || result.status !== 0) throw result.error || new Error('JVM check failed: ' + result.status);
}
const source = 'app/src/main/java/h/Hchat/';
const rules = fs.readFileSync(path.join(root, source, 'ui/miuix/MessageBlockRulesSupport.kt'), 'utf8');
const contacts = fs.readFileSync(path.join(root, source, 'ui/miuix/ContactLoadSupport.kt'), 'utf8');
function between(text, startText, endText) {
    const from = text.indexOf(startText);
    const to = text.indexOf(endText, from + startText.length);
    if (from < 0 || to < 0) throw new Error('Production boundary missing: ' + startText);
    return text.slice(from, to);
}
const selection = path.join(output, 'SelectionFunctions.kt');
fs.writeFileSync(selection, 'package h.Hchat.hooks.items.messageblock\n' +
    'data class ContactOption(val id: String, val label: String)\n' +
    between(rules, 'internal fun messageBlockBindingFromContact(', 'internal fun normalizedMessageBlockBinding(') +
    between(contacts, 'internal fun groupMemberEntry(', '\nsuspend fun loadAvatarBitmap('));
run(['-Xmx256m', '-cp', compiler.join(path.delimiter), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
    '-no-stdlib', '-no-reflect', '-classpath', [stdlib, json].join(path.delimiter), '-d', artifact, selection,
    ...['hooks/items/messageblock/MessageBlockFeature.kt', 'hooks/items/messageblock/MessageBlockSettings.kt',
        'hooks/api/model/WeChatMessage.kt', 'hooks/api/model/WeChatMessageTypes.kt',
        'hooks/api/model/WeChatParsedMessage.kt'].map(file => source + file),
    ...fs.readdirSync(path.join(root, 'scripts/tests/message_block')).filter(file => file.endsWith('.kt')).map(file => 'scripts/tests/message_block/' + file)]);
run(['-cp', [artifact, stdlib, json].join(path.delimiter), 'h.Hchat.hooks.items.messageblock.RuleRegressionKt']);
console.log('Test artifacts: ' + output);
