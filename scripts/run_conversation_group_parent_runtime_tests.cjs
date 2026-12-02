// Rebuild the parent persistence/apply regression from production bodies plus test doubles.
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');
const { spawnSync } = require('node:child_process');
const env = require('./lib/kotlin_test_env.cjs');

const root = env.root;
const { compiler, stdlib } = env.kotlinClasspath();
const json = env.jsonJar();
const output = fs.mkdtempSync(path.join(os.tmpdir(), 'hchat-conversation-parent-runtime-tests-'));
process.on('exit', () => fs.rmSync(output, { recursive: true, force: true }));
const artifact = path.join(output, 'parent-runtime.jar');
const java = process.env.JAVA || 'java';
const production = 'app/src/main/java/h/Hchat/hooks/items/conversationgroup/';

function source(file) {
    // 统一换行，避免 Windows 工作区的 CRLF 影响切片标记
    return fs.readFileSync(path.join(root, production, file), 'utf8').replaceAll('\r\n', '\n');
}

function between(text, start, end) {
    const from = text.indexOf(start);
    if (from < 0) throw new Error('Production marker missing: ' + start);
    const to = end == null ? text.length : text.indexOf(end, from + start.length);
    if (to < 0) throw new Error('Production marker missing: ' + end);
    return text.slice(from, to);
}

const runtimeFile = source('ConversationGroupRuntime.kt');
const applyBody = between(
    source('ConversationGroupParentPlanApplier.kt'),
    '        check(account == ConversationGroupStore.accountKey())',
    '        return successful'
)
    .replaceAll('ConversationGroupParentFailureTracker.remember(', 'rememberParentRestoreFailure(')
    .replaceAll('ConversationGroupParentRestoreStore.save(', 'saveOriginalParentRefs(')
    .replaceAll(
        'ConversationGroupParentWriter.update(database, chunk, parent, parentUpdateMethod, conversationStorage)',
        'updateParentRefs(database, chunk, parent)'
    ) + '        return successful\n';

const cleanupBody = between(
    source('ConversationGroupVirtualRowsCleaner.kt'),
    '        val existing = linkedSetOf<String>()',
    '\n    }\n}'
)
    .replaceAll('ConversationGroupUtils.value(', 'value(')
    .replaceAll('ConversationGroupRuntime::isVirtualTalker', '::isVirtualTalker');

const restoreFile = source('ConversationGroupParentRestoreStore.kt');
const loadFn = between(restoreFile, '    fun load(', '    fun save(')
    .replace('    fun load(', '    fun loadOriginalParentRefs(');
const saveFn = restoreFile
    .slice(restoreFile.indexOf('    fun save('), restoreFile.lastIndexOf('}'))
    .replace('    fun save(', '    fun saveOriginalParentRefs(');

const syncBody = between(
    runtimeFile,
    '    private fun syncDatabase(',
    '        var groups = ConversationGroupStore.load(context)'
)
    .replaceAll('ConversationGroupParentRestoreStore.load(prefs, account)', 'loadOriginalParentRefs(prefs, account)')
    .replaceAll(
        'ConversationGroupParentPlanApplier.apply(database, prefs, account, plan, parentUpdateMethod, conversationStorage)',
        'applyParentPlan(database, prefs, account, plan)'
    )
    .replaceAll('ConversationGroupVirtualRowsCleaner.cleanup(', 'cleanupVirtualRows(')
    .replace('    private fun syncDatabase(', '    fun syncDatabase(');

const header = [
    'package h.Hchat.hooks.items.conversationgroup',
    '',
    'import android.content.Context',
    'import android.content.SharedPreferences',
    'import h.Hchat.utils.HLog',
    'import org.json.JSONObject',
    'import java.util.LinkedHashMap',
    '',
    'internal object ParentRuntimeUnderTest {',
    '    private const val TAG = "ConversationGroupTest"',
    '    private const val KEY_ORIGINAL_PARENT_REFS = "original_parent_refs"',
    '    private const val PARENT_FAILURE_HISTORY_MAX = 4096',
    '    private const val PARENT_FAILURE_HISTORY_TTL_MS = 24 * 60 * 60 * 1000L',
    '    private const val VIRTUAL_PREFIX = "wxid_hchat_group_"',
    '    private val parentRestoreFailures = LinkedHashMap<String, Long>(128, 0.75f, true)',
    '    private val lifecycleLock = Any()',
    '    var activeGeneration = 1L',
    '    private var effectiveConversationSnapshot: Any? = null',
    '    private var parentUpdateMethod: java.lang.reflect.Method? = null',
    '    private var conversationStorage: Any? = null',
    '    private fun isRuntimeGenerationActive(generation: Long) = generation == activeGeneration',
    '    private fun isVirtualTalker(value: String?) = value?.startsWith(VIRTUAL_PREFIX) == true',
    '    private val automaticAvatarSources = mutableMapOf<String, String>()',
    '    private fun value(row: Map<String, String>, key: String) = row[key].orEmpty()',
    '    private fun rememberParentRestoreFailure(key: String): Boolean {',
    '        val now = System.currentTimeMillis()',
    '        val previous = parentRestoreFailures[key]',
    '        if (previous != null && now - previous < PARENT_FAILURE_HISTORY_TTL_MS) return false',
    '        parentRestoreFailures.remove(key)',
    '        parentRestoreFailures[key] = now',
    '        while (parentRestoreFailures.size > PARENT_FAILURE_HISTORY_MAX) {',
    '            val iterator = parentRestoreFailures.entries.iterator()',
    '            if (!iterator.hasNext()) break',
    '            iterator.next()',
    '            iterator.remove()',
    '        }',
    '        return true',
    '    }',
    '    private data class ConversationParents(val parents: Map<String, String>) {',
    '        fun officialIds(originals: Map<String, String>): Set<String> =',
    '            parents.keys.filterTo(linkedSetOf()) { talker ->',
    '                ConversationGroupParentPolicy.isOfficial(talker, 0, parents[talker]) ||',
    '                    ConversationGroupParentPolicy.isOfficial(talker, 0, originals[talker])',
    '            }',
    '    }',
    '    private fun loadConversationParents(',
    '        database: h.Hchat.hooks.api.runtime.WeChatDatabaseApi,',
    '        assigned: Set<String>',
    '    ) = ConversationParents(database.parents.filter { (talker, parent) ->',
    '        !isVirtualTalker(talker) && (talker in assigned || ConversationGroupParentPolicy.isModuleParent(parent))',
    '    })',
    '    private fun updateParentRefs(',
    '        database: h.Hchat.hooks.api.runtime.WeChatDatabaseApi,',
    '        talkers: List<String>,',
    '        parent: String',
    '    ): Boolean = database.updateParents(talkers, parent)',
    '',
    '    fun applyParentPlan(',
    '        database: h.Hchat.hooks.api.runtime.WeChatDatabaseApi,',
    '        prefs: SharedPreferences,',
    '        account: String,',
    '        plan: ConversationGroupParentPolicy.Plan',
    '    ): Set<String> {',
    applyBody,
    '    }',
    '',
    '    private fun cleanupVirtualRows(',
    '        database: h.Hchat.hooks.api.runtime.WeChatDatabaseApi,',
    '        desiredTalkers: Set<String>,',
    '        removeAvatarSource: (String) -> Unit',
    '    ) {',
    cleanupBody,
    '    }',
    '',
    loadFn,
    saveFn,
    syncBody,
    '    }',
    '}',
    ''
].join('\n');

const extracted = path.join(output, 'ParentRuntimeUnderTest.kt');
fs.writeFileSync(extracted, header);

function run(args) {
    const result = spawnSync(java, args, { cwd: root, encoding: 'utf8', timeout: 180000 });
    process.stdout.write(result.stdout || '');
    process.stderr.write(result.stderr || '');
    if (result.error || result.status !== 0) throw result.error || new Error('JVM check failed: ' + result.status);
}

const tests = 'scripts/tests/conversation_group_parent_runtime/';
run(['-Xmx256m', '-cp', compiler.join(path.delimiter), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
    '-no-stdlib', '-no-reflect', '-classpath', [stdlib, json].join(path.delimiter), '-d', artifact,
    production + 'ConversationGroupParentPolicy.kt', extracted,
    ...fs.readdirSync(path.join(root, tests)).filter(file => file.endsWith('.kt')).map(file => tests + file)]);
run(['-cp', [artifact, stdlib, json].join(path.delimiter),
    'h.Hchat.hooks.items.conversationgroup.ParentRuntimeRegressionKt']);
console.log('Test artifacts: ' + output);
