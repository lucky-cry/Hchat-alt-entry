const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const { spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..');
const env = require('./lib/kotlin_test_env.cjs');
const { compiler, stdlib } = env.kotlinClasspath();
const output = fs.mkdtempSync(path.join(os.tmpdir(), 'hchat-conversation-home-tests-'));
const artifact = path.join(output, 'home.jar');
function run(args) {
    const result = spawnSync(process.env.JAVA || 'java', args, {
        cwd: root,
        encoding: 'utf8',
        timeout: 60000
    });
    process.stdout.write(result.stdout || '');
    process.stderr.write(result.stderr || '');
    if (result.error || result.status !== 0) throw result.error || new Error(`JVM check failed: ${result.status}`);
}
run([
    '-Xmx256m', '-cp', compiler.join(path.delimiter),
    'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
    '-no-stdlib', '-no-reflect', '-classpath', stdlib, '-d', artifact,
    'app/src/main/java/h/Hchat/hooks/items/conversationgroup/ConversationGroupHomeVisibility.kt',
    'scripts/tests/conversation_group_home/HomeVisibilityRegression.kt'
]);
run(['-cp', [artifact, stdlib].join(path.delimiter),
    'h.Hchat.hooks.items.conversationgroup.HomeVisibilityRegressionKt']);
