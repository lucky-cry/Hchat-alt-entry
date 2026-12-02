// Compile the production cursor helper with Android cursor test doubles, without Gradle.
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const { spawnSync } = require('node:child_process');
const env = require('./lib/kotlin_test_env.cjs');
const root = env.root;
const { compiler, stdlib } = env.kotlinClasspath();
const output = fs.mkdtempSync(path.join(os.tmpdir(), 'hchat-conversation-official-tests-'));
const artifact = path.join(output, 'cursors.jar');
const java = process.env.JAVA || 'java';
function run(args) {
    const result = spawnSync(java, args, {cwd: root, encoding: 'utf8', timeout: 60000});
    process.stdout.write(result.stdout || '');
    process.stderr.write(result.stderr || '');
    if (result.error || result.status !== 0) throw result.error || new Error('JVM check failed: ' + result.status);
}
run(['-Xmx256m', '-cp', compiler.join(path.delimiter), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
    '-no-stdlib', '-no-reflect', '-classpath', stdlib, '-d', artifact,
    'app/src/main/java/h/Hchat/hooks/items/conversationgroup/ConversationGroupOfficialCursor.kt',
    'scripts/tests/conversation_group_official/AndroidCursor.kt',
    'scripts/tests/conversation_group_official/OfficialCursorRegression.kt']);
run(['-cp', [artifact, stdlib].join(path.delimiter),
    'h.Hchat.hooks.items.conversationgroup.OfficialCursorRegressionKt']);
console.log('Test artifacts: ' + output);
