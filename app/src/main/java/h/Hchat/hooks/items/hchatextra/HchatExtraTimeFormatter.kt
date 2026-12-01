package h.Hchat.hooks.items.hchatextra

import java.lang.reflect.Field
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap

/** 红包记录时间、时间戳提取等纯格式化逻辑。 */
internal object HchatExtraTimeFormatter {
    private val redPacketTimeSecondsRange = 1_262_304_000L..4_102_444_800L
    private val redPacketTimeMillisRange = 1_262_304_000_000L..4_102_444_800_000L
    private val timeFormatterCache = ConcurrentHashMap<String, DateTimeFormatter>()

    fun timeFormatter(pattern: String): DateTimeFormatter =
        timeFormatterCache.getOrPut(pattern) { DateTimeFormatter.ofPattern(pattern) }

    fun formatRecordTime(timestamp: Long): String {
        val localDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(timestamp), ZoneId.systemDefault())
        val today = LocalDate.now()
        val pattern = when {
            localDateTime.toLocalDate() == today -> "HH:mm:ss"
            localDateTime.year == today.year -> "M月d日 HH:mm:ss"
            else -> "yyyy年M月d日 HH:mm:ss"
        }
        return localDateTime.format(timeFormatter(pattern))
    }

    fun recordTimeWithoutSecondsCandidates(timestamp: Long): Set<String> {
        val localDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(timestamp), ZoneId.systemDefault())
        val today = LocalDate.now()
        val patterns = linkedSetOf("HH:mm")
        if (localDateTime.toLocalDate() != today) {
            patterns += "M月d日 HH:mm"
            if (localDateTime.year != today.year) {
                patterns += "yyyy年M月d日 HH:mm"
            }
        }
        return patterns.mapTo(linkedSetOf()) {
            localDateTime.format(timeFormatter(it))
        }
    }

    fun normalizeTimeText(text: CharSequence?): String {
        return text?.toString()?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
    }

    fun findTimestampInObject(
        value: Any?,
        depth: Int,
        visited: MutableSet<Any>,
        fieldsOf: (Class<*>) -> List<Field>
    ): Long? {
        if (value == null || depth > 4 || !visited.add(value)) return null
        when (value) {
            is String -> return timestampFromString(value)
            is Number -> return timestampFromNumber(value)
        }
        val clazz = value.javaClass
        if (clazz.isPrimitive ||
            clazz.isArray ||
            clazz.name.startsWith("android.") ||
            clazz.name.startsWith("java.") ||
            clazz.name.startsWith("kotlin.")
        ) {
            return null
        }
        fieldsOf(clazz).forEach { field ->
            val fieldValue = h.Hchat.utils.KavaReflector.readField(field, value) ?: return@forEach
            when (fieldValue) {
                is String -> timestampFromString(fieldValue)?.let { return it }
                is Number -> timestampFromNumber(fieldValue)?.let { return it }
                else -> findTimestampInObject(fieldValue, depth + 1, visited, fieldsOf)?.let { return it }
            }
        }
        return null
    }

    fun newVisitedSet(): MutableSet<Any> =
        Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())

    private fun timestampFromString(value: String): Long? {
        val clean = value.trim()
        if (clean.length == 10 && clean.all { it.isDigit() }) {
            return timestampFromSeconds(clean.toLongOrNull())
        }
        if (clean.length == 13 && clean.all { it.isDigit() }) {
            return clean.toLongOrNull()?.takeIf { it in redPacketTimeMillisRange }
        }
        return null
    }

    private fun timestampFromNumber(value: Number): Long? {
        val raw = value.toLong()
        if (raw in redPacketTimeSecondsRange) return raw * 1000L
        if (raw in redPacketTimeMillisRange) return raw
        return null
    }

    private fun timestampFromSeconds(value: Long?): Long? {
        val seconds = value ?: return null
        return seconds.takeIf { it in redPacketTimeSecondsRange }?.times(1000L)
    }
}
