package h.Hchat.hooks.items.script.agent

import android.content.Context
import android.system.Os
import h.Hchat.hooks.items.script.ScriptPluginRuntime
import h.Hchat.hooks.items.script.ScriptPluginSettings
import h.Hchat.hooks.items.script.ScriptPluginTransactionCoordinator
import h.Hchat.preferences.HchatStorage
import h.Hchat.utils.HLog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.Properties
import java.util.UUID
import java.util.concurrent.TimeUnit

internal const val PREFIX = "hchat.workspace."
internal const val MAX_FILES = 512
internal const val MAX_TOTAL_BYTES = 32L * 1024L * 1024L
internal const val MAX_TEXT_BYTES = 2L * 1024L * 1024L
internal const val MAX_PATCH_BYTES = 4L * 1024L * 1024L
internal const val MAX_READ_CHARS = 128_000
internal const val MAX_SEARCH_RESULTS = 200
internal const val MAX_LIST_RESULTS = 500
internal const val MAX_ACCESS_RESULTS = 500
internal const val MAX_DIFF_CHARS = 96_000
internal const val WORKSPACE_MAX_AGE_MS = 24L * 60L * 60L * 1_000L
internal const val TRANSACTION_READY_SUFFIX = ".ready"
internal const val TRANSACTION_COMMITTED_SUFFIX = ".committed"


    internal data class TreeEntry(val directory: Boolean, val size: Long, val digest: String)

    internal fun TreeEntry?.serialized(): String = when (this) {
        null -> "missing"
        else -> "${if (directory) "directory" else "file"}:$size:$digest"
    }

    internal fun pathState(root: File, relative: String): String {
        val requested = File(root, relative).absoluteFile
        val target = requested.canonicalFile
        require(target == root || target.path.startsWith(root.path + File.separator)) {
            "变更路径超出插件目录: $relative"
        }
        return when {
            !target.exists() -> null
            target.isDirectory -> TreeEntry(true, 0L, "")
            else -> TreeEntry(false, target.length(), fileDigest(target))
        }.serialized()
    }

    internal fun applyChangedPaths(
        stage: File,
        prepared: File,
        change: ScriptPluginAgentWorkspaceChange
    ) {
        change.deletedPaths.sortedByDescending { it.count { char -> char == '/' } }.forEach { relative ->
            deleteTreeIfExists(File(prepared, relative))
        }
        (change.createdPaths + change.modifiedPaths)
            .distinct()
            .sortedBy { it.count { char -> char == '/' } }
            .forEach { relative ->
                val source = File(stage, relative)
                val destination = File(prepared, relative)
                require(source.exists()) { "暂存变更路径不存在: $relative" }
                if (source.isDirectory) {
                    if (destination.exists() && !destination.isDirectory) deleteTree(destination)
                    if (!destination.isDirectory) check(destination.mkdirs()) { "创建目录失败: $relative" }
                } else {
                    deleteTreeIfExists(destination)
                    copyPath(source, destination)
                }
            }
    }

    internal data class StageValidation(
        val draft: ScriptPluginAgentDraft,
        val validation: ScriptPluginAgentValidation
    )

    internal data class ChangeSummary(
        val created: List<String>,
        val modified: List<String>,
        val deleted: List<String>,
        val diff: String,
        val diffTruncated: Boolean
    ) {
        val hasChanges: Boolean get() = created.isNotEmpty() || modified.isNotEmpty() || deleted.isNotEmpty()
    }

    internal fun changeSummary(
        beforeStates: Map<String, String>,
        beforeRoot: File,
        afterRoot: File,
        pathPrefix: String = ".",
        includeDiff: Boolean = true
    ): ChangeSummary {
        val afterStates = snapshot(afterRoot).mapValues { it.value.serialized() }
        fun included(path: String): Boolean {
            return pathPrefix == "." || path == pathPrefix || path.startsWith(pathPrefix + "/")
        }
        val created = (afterStates.keys - beforeStates.keys).filter(::included).sorted()
        val deleted = (beforeStates.keys - afterStates.keys).filter(::included).sorted()
        val modified = (beforeStates.keys intersect afterStates.keys)
            .filter { included(it) && beforeStates[it] != afterStates[it] }
            .sorted()
        val builder = StringBuilder()
        var truncated = false
        for (path in if (includeDiff) created + modified + deleted else emptyList()) {
            val oldFile = File(beforeRoot, path)
            val newFile = File(afterRoot, path)
            val section = when {
                path in created -> fileDiff(path, null, newFile)
                path in deleted -> fileDiff(path, oldFile, null)
                else -> fileDiff(path, oldFile, newFile)
            }
            val separator = if (builder.isEmpty()) "" else "\n\n"
            if (builder.length + separator.length + section.length > MAX_DIFF_CHARS) {
                val remaining = (MAX_DIFF_CHARS - builder.length - separator.length).coerceAtLeast(0)
                builder.append(separator).append(section.take(remaining))
                truncated = true
                break
            }
            builder.append(separator).append(section)
        }
        if (truncated) builder.append("\n... diff 已截断，请按 path 分段调用 show_diff ...")
        return ChangeSummary(created, modified, deleted, builder.toString(), truncated)
    }

    internal fun fileDiff(path: String, before: File?, after: File?): String {
        if (before?.isDirectory == true || after?.isDirectory == true) {
            return when {
                before == null -> "diff --git a/$path b/$path\nnew directory $path"
                after == null -> "diff --git a/$path b/$path\ndeleted directory $path"
                else -> "diff --git a/$path b/$path\npath type changed $path"
            }
        }
        val oldText = before?.let(::readDiffText)
        val newText = after?.let(::readDiffText)
        if ((before != null && oldText == null) || (after != null && newText == null)) {
            return "diff --git a/$path b/$path\nBinary files differ"
        }
        return ScriptPluginAgentUnifiedDiff.textDiff(path, oldText, newText)
    }

    internal fun readDiffText(file: File): String? {
        if (!file.isFile || file.length() > MAX_TEXT_BYTES) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        return bytes.toString(Charsets.UTF_8).takeIf { isText(bytes) }
    }

    internal fun draftFromStage(pluginId: String, stage: File): ScriptPluginAgentDraft {
        val main = File(stage, "main.java")
        val info = File(stage, "info.prop")
        require(main.isFile) { "插件缺少 main.java" }
        require(info.isFile) { "插件缺少 info.prop" }
        require(main.length() <= MAX_TEXT_BYTES && info.length() <= MAX_TEXT_BYTES) { "插件主文件超过大小限制" }
        val infoText = info.readText(Charsets.UTF_8)
        val properties = Properties().apply { runCatching { load(infoText.reader()) } }
        return ScriptPluginAgentValidator.normalize(
            ScriptPluginAgentDraft(
                pluginName = properties.getProperty("name").orEmpty(),
                pluginId = pluginId,
                infoProp = infoText,
                mainJava = main.readText(Charsets.UTF_8),
                summary = ""
            )
        )
    }

    internal fun validateStage(pluginId: String, stage: File): StageValidation {
        val draft = draftFromStage(pluginId, stage)
        val issues = ScriptPluginAgentValidator.validate(
            draft,
            mainSource = File(stage, "main.java").readText(Charsets.UTF_8)
        ).issues.toMutableList()
        stage.walkTopDown().filter { file ->
            file.isFile && file.relativeTo(stage).invariantSeparatorsPath != "main.java" &&
                file.extension.lowercase() in setOf("java", "bsh", "js", "kt")
        }.forEach { file ->
            val relative = file.relativeTo(stage).invariantSeparatorsPath
            if (file.length() > MAX_TEXT_BYTES) {
                issues += ScriptPluginAgentIssue(
                    ScriptPluginAgentIssueLevel.ERROR,
                    "$relative 超过 ${MAX_TEXT_BYTES / 1024 / 1024} MB，不能执行静态检查"
                )
                return@forEach
            }
            val bytes = runCatching { file.readBytes() }.getOrNull()
            if (bytes == null || !isText(bytes)) {
                issues += ScriptPluginAgentIssue(
                    ScriptPluginAgentIssueLevel.ERROR,
                    "$relative 不是可静态检查的文本代码"
                )
                return@forEach
            }
            issues += ScriptPluginAgentValidator.validateAdditionalCode(
                relative,
                bytes.toString(Charsets.UTF_8)
            )
        }
        return StageValidation(
            draft,
            ScriptPluginAgentValidation(issues.distinctBy { it.level to it.message })
        )
    }

    internal fun snapshot(root: File): Map<String, TreeEntry> {
        if (!root.isDirectory) return emptyMap()
        val result = LinkedHashMap<String, TreeEntry>()
        root.walkTopDown().filter { it != root }.forEach { file ->
            val relative = file.relativeTo(root).invariantSeparatorsPath
            result[relative] = if (file.isDirectory) {
                TreeEntry(true, 0L, "")
            } else {
                TreeEntry(false, file.length(), fileDigest(file))
            }
        }
        return result
    }

    internal fun treeFingerprint(root: File): String {
        return treeFingerprint(snapshot(root))
    }

    internal fun treeFingerprint(entries: Map<String, TreeEntry>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        entries.toSortedMap().forEach { (path, entry) ->
            digest.update(path.toByteArray(Charsets.UTF_8))
            digest.update(if (entry.directory) 1.toByte() else 0.toByte())
            digest.update(entry.size.toString().toByteArray(Charsets.US_ASCII))
            digest.update(entry.digest.toByteArray(Charsets.US_ASCII))
        }
        return digest.digest().toHex()
    }

    internal fun fileDigest(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count <= 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHex()
    }

    internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

    internal fun copyTree(source: File, destination: File) {
        require(source.isDirectory) { "源目录不存在: ${source.path}" }
        source.walkTopDown().forEach { file ->
            val canonical = runCatching { file.canonicalFile }.getOrDefault(file)
            // 符号链接按链接目标内容复制为普通文件（防逃逸由上层 canonical 检查保证）
            val relative = file.relativeTo(source)
            val target = File(destination, relative.path)
            if (canonical.isDirectory) {
                if (!target.isDirectory) check(target.mkdirs()) { "创建目录失败: ${target.name}" }
            } else {
                target.parentFile?.mkdirs()
                FileInputStream(canonical).use { input -> FileOutputStream(target).use { output -> input.copyTo(output) } }
            }
        }
        enforceLimits(destination)
    }

    internal fun copyDirectorySnapshot(source: File, destination: File, errorMessage: String) {
        val sourceFingerprint = treeFingerprint(source)
        try {
            deleteBackupArtifacts(destination)
            copyTree(source, destination)
            check(treeFingerprint(source) == sourceFingerprint) { "源插件目录在备份时发生变化" }
            check(treeFingerprint(destination) == sourceFingerprint) { "备份目录内容不完整" }
            writeTransactionMarker(transactionReadyMarker(destination), sourceFingerprint)
        } catch (error: Throwable) {
            runCatching { deleteBackupArtifacts(destination) }
            throw IllegalStateException("$errorMessage：${error.message ?: error.javaClass.simpleName}", error)
        }
    }

    internal fun transactionReadyMarker(backup: File): File {
        return File(backup.parentFile, backup.name + TRANSACTION_READY_SUFFIX)
    }

    internal fun transactionCommittedMarker(backup: File): File {
        return File(backup.parentFile, backup.name + TRANSACTION_COMMITTED_SUFFIX)
    }

    internal fun writeTransactionMarker(marker: File, value: String) {
        FileOutputStream(marker).use { output ->
            output.write(value.toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
    }

    internal fun transactionMarkerValue(marker: File): String? {
        if (!marker.isFile || marker.length() !in 1L..128L) return null
        return runCatching { marker.readText(Charsets.UTF_8) }.getOrNull()
    }

    internal fun hasValidReadyMarker(backup: File): Boolean {
        val expected = transactionMarkerValue(transactionReadyMarker(backup)) ?: return false
        if (!expected.matches(Regex("[0-9a-f]{64}"))) return false
        return runCatching { treeFingerprint(backup) == expected }.getOrDefault(false)
    }

    internal fun isTransactionCommitted(backup: File): Boolean {
        return transactionMarkerValue(transactionCommittedMarker(backup)) == "complete"
    }

    internal fun deleteBackupArtifacts(backup: File) {
        deleteTreeIfExists(backup)
        listOf(transactionReadyMarker(backup), transactionCommittedMarker(backup)).forEach { marker ->
            if (marker.exists()) check(marker.delete()) { "删除事务标记失败: ${marker.name}" }
        }
    }

    internal fun replaceDirectory(source: File, target: File, errorMessage: String) {
        require(source.isDirectory) { "$errorMessage：源目录不存在" }
        if (!target.exists()) {
            val moved = runCatching { Os.rename(source.absolutePath, target.absolutePath) }.isSuccess
            if (moved) return
        }
        val sourceFingerprint = treeFingerprint(source)
        try {
            if (!target.exists()) {
                check(target.mkdirs()) { "$errorMessage：创建目标目录失败" }
            }
            require(target.isDirectory) { "$errorMessage：目标不是目录" }
            synchronizeDirectorySnapshot(source, target)
            check(treeFingerprint(source) == sourceFingerprint) { "源目录在复制时发生变化" }
            check(treeFingerprint(target) == sourceFingerprint) { "目标目录内容不完整" }
        } catch (error: Throwable) {
            throw IllegalStateException("$errorMessage：${error.message ?: error.javaClass.simpleName}", error)
        }
    }

    internal fun synchronizeDirectorySnapshot(source: File, target: File) {
        val sourceEntries = snapshot(source)
        val targetEntries = snapshot(target)
        targetEntries.keys
            .filter { path ->
                val sourceEntry = sourceEntries[path]
                sourceEntry == null || sourceEntry.directory != targetEntries.getValue(path).directory
            }
            .sortedByDescending { it.count { char -> char == '/' } }
            .forEach { path -> deleteTreeIfExists(File(target, path)) }

        sourceEntries.entries
            .filter { it.value.directory }
            .sortedBy { it.key.count { char -> char == '/' } }
            .forEach { (path, _) ->
                val destination = File(target, path)
                if (!destination.isDirectory) check(destination.mkdirs()) { "创建目录失败: $path" }
            }
        sourceEntries.entries
            .filterNot { it.value.directory }
            .forEach { (path, sourceEntry) ->
                if (targetEntries[path] == sourceEntry) return@forEach
                val destination = File(target, path)
                deleteTreeIfExists(destination)
                copyPath(File(source, path), destination)
            }
        enforceLimits(target)
    }

    internal fun copyPath(source: File, destination: File) {
        require(source.absoluteFile == source.canonicalFile) { "不支持恢复符号链接: ${source.name}" }
        if (source.isDirectory) {
            copyTree(source, destination)
        } else {
            destination.parentFile?.let { parent ->
                if (!parent.isDirectory) check(parent.mkdirs()) { "创建恢复目录失败: ${parent.name}" }
            }
            FileInputStream(source).use { input ->
                FileOutputStream(destination).use { output -> input.copyTo(output) }
            }
        }
    }

    internal fun enforceLimits(root: File) {
        var files = 0
        var bytes = 0L
        root.walkTopDown().filter { it.isFile }.forEach { file ->
            files++
            bytes += file.length()
            require(files <= MAX_FILES) { "插件文件数量超过 $MAX_FILES" }
            require(bytes <= MAX_TOTAL_BYTES) { "插件总大小超过 ${MAX_TOTAL_BYTES / 1024 / 1024} MB" }
        }
    }

    internal fun File.resolveSymlink(): File {
        return runCatching {
            if (absoluteFile != canonicalFile) canonicalFile else this
        }.getOrDefault(this)
    }

    internal fun atomicWrite(target: File, content: String) {
        val temp = File(target.parentFile, ".${target.name}.agent.tmp")
        FileOutputStream(temp).use { output ->
            output.write(content.toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        try {
            Os.rename(temp.absolutePath, target.absolutePath)
        } catch (error: Throwable) {
            temp.delete()
            throw IllegalStateException("写入文件失败: ${target.name}", error)
        }
    }

    internal fun deleteTree(target: File) {
        val absolute = target.absoluteFile
        val canonical = target.canonicalFile
        if (absolute != canonical) {
            // 符号链接：只删除链接本身，不递归（防止误删链接目标内容）
            check(target.delete()) { "删除失败: ${target.name}" }
            return
        }
        if (target.isDirectory) target.listFiles()?.forEach(::deleteTree)
        check(target.delete()) { "删除失败: ${target.name}" }
    }

    internal fun deleteTreeIfExists(target: File) {
        if (target.exists()) deleteTree(target)
    }

    internal fun isText(bytes: ByteArray): Boolean {
        val count = minOf(bytes.size, 8_192)
        var controls = 0
        for (index in 0 until count) {
            val value = bytes[index].toInt() and 0xff
            if (value == 0) return false
            if (value < 9 || value in 14..31) controls++
        }
        return count == 0 || controls * 10 < count
    }

    internal fun contextLines(lines: List<String>, from: Int, until: Int): JSONArray {
        val result = JSONArray()
        for (index in from.coerceAtLeast(0) until until.coerceAtMost(lines.size)) {
            result.put(JSONObject().apply {
                put("line", index + 1)
                put("text", lines[index].take(500))
            })
        }
        return result
    }

    internal fun wildcardRegex(pattern: String): Regex {
        val source = buildString {
            append('^')
            val value = pattern.replace('\\', '/')
            if (!value.contains('/')) append("(?:.*/)?")
            var index = 0
            while (index < value.length) {
                val char = value[index]
                when (char) {
                    '*' -> {
                        if (value.getOrNull(index + 1) == '*') {
                            if (value.getOrNull(index + 2) == '/') {
                                append("(?:.*/)?")
                                index += 2
                            } else {
                                append(".*")
                                index++
                            }
                        } else {
                            append("[^/]*")
                        }
                    }
                    '?' -> append("[^/]")
                    '.', '(', ')', '[', ']', '{', '}', '+', '^', '$', '|', '\\' -> append('\\').append(char)
                    else -> append(char)
                }
                index++
            }
            append('$')
        }
        return Regex(source, RegexOption.IGNORE_CASE)
    }

    internal fun normalize(name: String): String = name.trim().removePrefix("local.").removePrefix(PREFIX)

    internal fun tool(
        tools: JSONArray,
        shortName: String,
        description: String,
        properties: Map<String, JSONObject>,
        required: List<String>
    ) {
        tools.put(JSONObject().apply {
            put("name", PREFIX + shortName)
            put("description", description)
            put("inputSchema", JSONObject().apply {
                put("type", "object")
                put("properties", JSONObject(properties))
                put("required", JSONArray(required))
                put("additionalProperties", false)
            })
        })
    }

    internal fun stringSchema(description: String, minLength: Int = 1): JSONObject = JSONObject().apply {
        put("type", "string")
        put("description", description)
        put("minLength", minLength)
    }

    internal fun booleanSchema(description: String, default: Boolean): JSONObject = JSONObject().apply {
        put("type", "boolean")
        put("description", description)
        put("default", default)
    }

    internal fun integerSchema(description: String, default: Int, minimum: Int, maximum: Int? = null): JSONObject = JSONObject().apply {
        put("type", "integer")
        put("description", description)
        put("default", default)
        put("minimum", minimum)
        maximum?.let { put("maximum", it) }
    }

    internal fun workspaceRoot(context: Context): File {
        // 用 filesDir（应用私有持久目录，系统不会清理）替代 cacheDir，
        // 否则缓存被系统清理会导致 Agent 暂存区丢失、会话恢复失败、Agent 反复重试死循环
        return File(context.filesDir, "Hchat_agent_plugin_workspaces").apply {
            if (!isDirectory) check(mkdirs()) { "创建 Agent 工作区目录失败" }
        }
    }

    internal fun changeStage(context: Context, change: ScriptPluginAgentWorkspaceChange): File {
        val root = workspaceRoot(context).canonicalFile
        val stage = File(change.stagingPath).canonicalFile
        require(stage.parentFile == root && stage.isDirectory) { "插件暂存工作区无效或已失效" }
        return stage
    }

    internal fun checkpointStage(context: Context, stagingPath: String): File {
        val root = workspaceRoot(context).canonicalFile
        val requested = File(stagingPath).absoluteFile
        val stage = requested.canonicalFile
        require(requested == stage && stage.parentFile == root && stage.isDirectory) {
            "插件暂存工作区无效或已失效"
        }
        return stage
    }

    internal fun isSafeCheckpointPath(value: String): Boolean {
        if (value.isBlank() || value.length > 240 || value.contains('\u0000') || value.contains('\\')) return false
        if (value.startsWith('/') || value.endsWith('/')) return false
        return value.split('/').none { it.isBlank() || it == "." || it == ".." }
    }

    internal fun cleanupOldWorkspaces(context: Context) {
        val cutoff = System.currentTimeMillis() - WORKSPACE_MAX_AGE_MS
        workspaceRoot(context).listFiles()?.filter { it.isDirectory && it.lastModified() < cutoff }
            ?.forEach { runCatching { deleteTree(it) } }
    }

    internal fun recoverInterruptedTransactions(context: Context, root: File) {
        ScriptPluginTransactionCoordinator.withPluginLocks(context, emptyList()) {
            val pattern = Regex("^\\.(.+)\\.agent-(new|old|copy)-([A-Za-z0-9]+)$")
            val artifacts = root.listFiles()?.mapNotNull { file ->
                val match = pattern.matchEntire(file.name) ?: return@mapNotNull null
                val pluginId = match.groupValues[1]
                if (pluginId != ScriptPluginAgentValidator.safePluginId(pluginId)) return@mapNotNull null
                Triple(pluginId, match.groupValues[2], file)
            }.orEmpty()
            artifacts.groupBy { it.first }.forEach { (pluginId, entries) ->
                ScriptPluginTransactionCoordinator.withPluginLocks(context, listOf(pluginId)) pluginRecovery@ {
                    val requestedTarget = File(root, pluginId).absoluteFile
                    val target = runCatching { requestedTarget.canonicalFile }.getOrNull()
                        ?: return@pluginRecovery
                    if (target.parentFile != root || requestedTarget != target) return@pluginRecovery
                    val backups = entries.filter { it.second == "old" }.map { it.third }
                        .sortedByDescending { it.lastModified() }
                    val copies = entries.filter { it.second == "copy" }.map { it.third }
                        .sortedByDescending { it.lastModified() }
                    val allBackups = backups + copies
                    val corruptBackups = allBackups.filter { backup ->
                        !isTransactionCommitted(backup) &&
                            transactionReadyMarker(backup).isFile &&
                            !hasValidReadyMarker(backup)
                    }
                    if (corruptBackups.isNotEmpty()) {
                        HLog.e(
                            "[Hchat:ScriptAgent] 插件事务备份校验失败，已保留现场: " +
                                corruptBackups.joinToString { it.path }
                        )
                        return@pluginRecovery
                    }
                    val pendingBackups = allBackups.filter { backup ->
                        hasValidReadyMarker(backup) && !isTransactionCommitted(backup)
                    }.toMutableList()
                    if (!target.exists()) {
                        pendingBackups += backups.filter { backup ->
                            !transactionReadyMarker(backup).exists() && !isTransactionCommitted(backup)
                        }
                    }
                    val recoveryBackup = pendingBackups.distinct().maxByOrNull { backup ->
                        transactionReadyMarker(backup).lastModified().coerceAtLeast(backup.lastModified())
                    }
                    if (recoveryBackup != null) {
                        val recovered = runCatching {
                            replaceDirectory(recoveryBackup, target, "恢复插件事务备份失败")
                        }.onFailure { error ->
                            HLog.e("[Hchat:ScriptAgent] 恢复插件事务失败: ${recoveryBackup.path}", error)
                        }.isSuccess
                        if (!recovered) return@pluginRecovery
                    }
                    entries.filter { it.third != target }.forEach { (_, type, artifact) ->
                        runCatching {
                            if (type == "new") deleteTreeIfExists(artifact) else deleteBackupArtifacts(artifact)
                        }.onFailure { error ->
                            HLog.e("[Hchat:ScriptAgent] 清理插件事务残留失败: ${artifact.path}", error)
                        }
                    }
                }
            }
        }
    }
