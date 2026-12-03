package h.Hchat.hooks.items.scheduledtask

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 定时任务纯逻辑回归：计划时间归一化/下一次时间/保存归一化/类型判定/编解码。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScheduledTaskSettingsTest {
    private val now = 1_800_000_000_000L

    private fun task(
        planTime: Long = now + 60_000L,
        planTimes: List<Long> = emptyList(),
        repeatType: Int = ScheduledTaskSettings.REPEAT_NONE,
        repeatDays: Set<Int> = emptySet(),
        targetType: Int = ScheduledTaskSettings.TARGET_CHAT,
        sendChannel: Int = ScheduledTaskSettings.SEND_CHANNEL_MODULE,
        intervalSeconds: Int = 0,
        mediaIntervalSeconds: Int = 0,
        content: String = " hello ",
        items: List<ScheduledTaskContentItem> = emptyList()
    ) = ScheduledTaskSettings.newDraft(now).copy(
        planTime = planTime,
        planTimes = planTimes,
        repeatType = repeatType,
        repeatDays = repeatDays,
        targetType = targetType,
        sendChannel = sendChannel,
        intervalSeconds = intervalSeconds,
        mediaIntervalSeconds = mediaIntervalSeconds,
        content = content,
        items = items
    )

    @Test
    fun normalizedPlanTimesFiltersSortsAndDedupes() {
        assertEquals(listOf(10L, 20L, 30L), ScheduledTaskSettings.normalizedPlanTimes(task(planTimes = listOf(30L, 0L, 10L, 20L, 10L))))
        assertEquals(listOf(50L), ScheduledTaskSettings.normalizedPlanTimes(task(planTimes = emptyList(), planTime = 50L)))
        assertTrue(ScheduledTaskSettings.normalizedPlanTimes(task(planTimes = emptyList(), planTime = 0L)).isEmpty())
    }

    @Test
    fun calculateNextPlanTimeDailyAndWeekly() {
        val base = now
        assertEquals(0L, ScheduledTaskSettings.calculateNextPlanTime(0L, ScheduledTaskSettings.REPEAT_DAILY, emptySet()))
        assertEquals(base, ScheduledTaskSettings.calculateNextPlanTime(base, ScheduledTaskSettings.REPEAT_NONE, emptySet()))

        val nextDay = ScheduledTaskSettings.calculateNextPlanTime(base, ScheduledTaskSettings.REPEAT_DAILY, emptySet())
        assertTrue(nextDay > base)

        val weekly = ScheduledTaskSettings.calculateNextPlanTime(
            base,
            ScheduledTaskSettings.REPEAT_WEEKLY,
            setOf(Calendar.MONDAY, Calendar.FRIDAY)
        )
        val day = Calendar.getInstance().apply { timeInMillis = weekly }.get(Calendar.DAY_OF_WEEK)
        assertTrue(day in setOf(Calendar.MONDAY, Calendar.FRIDAY))
        assertTrue(weekly > base)
    }

    @Test
    fun resolveNextPlanTimeMovesPastDailyPlanIntoFuture() {
        val past = now - 5L * 24 * 60 * 60 * 1000
        assertEquals(past, ScheduledTaskSettings.resolveNextPlanTime(past, ScheduledTaskSettings.REPEAT_NONE, emptySet(), now))
        val next = ScheduledTaskSettings.resolveNextPlanTime(past, ScheduledTaskSettings.REPEAT_DAILY, emptySet(), now)
        assertTrue(next > now)
        assertEquals(0L, ScheduledTaskSettings.resolveNextPlanTime(0L, ScheduledTaskSettings.REPEAT_DAILY, emptySet(), now))
    }

    @Test
    fun normalizeForSaveClampsAndCleansFields() {
        val normalized = ScheduledTaskSettings.normalizeForSave(
            task(
                planTimes = listOf(300L, 100L, 100L),
                targetType = 99,
                sendChannel = 99,
                intervalSeconds = 99_999,
                mediaIntervalSeconds = -5,
                content = "  hi  ",
                repeatDays = setOf(Calendar.MONDAY, 42)
            )
        )
        assertEquals(ScheduledTaskSettings.TARGET_CHAT, normalized.targetType)
        assertEquals(ScheduledTaskSettings.SEND_CHANNEL_MODULE, normalized.sendChannel)
        assertEquals(3600, normalized.intervalSeconds)
        assertEquals(0, normalized.mediaIntervalSeconds)
        assertEquals(100L, normalized.planTime)
        assertEquals(listOf(100L, 300L), normalized.planTimes)
        assertEquals(setOf(Calendar.MONDAY), normalized.repeatDays)
        assertEquals(ScheduledTaskSettings.STATUS_PENDING, normalized.status)
        assertEquals("hi", normalized.content)
    }

    @Test
    fun typeHelpersAndValidators() {
        assertTrue(ScheduledTaskSettings.scheduledTypeUsesText(ScheduledTaskSettings.TYPE_TEXT))
        assertTrue(ScheduledTaskSettings.scheduledTypeUsesText(ScheduledTaskSettings.TYPE_XML))
        assertFalse(ScheduledTaskSettings.scheduledTypeUsesText(ScheduledTaskSettings.TYPE_IMAGE))
        assertTrue(ScheduledTaskSettings.scheduledTypeUsesMedia(ScheduledTaskSettings.TYPE_IMAGE))
        assertFalse(ScheduledTaskSettings.scheduledTypeUsesMedia(ScheduledTaskSettings.TYPE_SELECTED_MESSAGE))
        assertTrue(ScheduledTaskSettings.scheduledTypeIsValid(ScheduledTaskSettings.TYPE_SELECTED_MESSAGE))
        assertFalse(ScheduledTaskSettings.scheduledTypeIsValid(99))
        assertTrue(ScheduledTaskSettings.targetTypeIsValid(ScheduledTaskSettings.TARGET_MOMENTS))
        assertFalse(ScheduledTaskSettings.targetTypeIsValid(3))
        assertTrue(ScheduledTaskSettings.sendChannelIsValid(ScheduledTaskSettings.SEND_CHANNEL_OFFICIAL))
        assertFalse(ScheduledTaskSettings.sendChannelIsValid(2))
    }

    @Test
    fun encodeThenParseRoundTrip() {
        val original = ScheduledTaskSettings.normalizeForSave(task(planTimes = listOf(100L, 200L)))
        val parsed = ScheduledTaskSettings.parseTasks(ScheduledTaskSettings.encodeTasks(listOf(original))).single()
        assertEquals(original.id, parsed.id)
        assertEquals(original.planTimes, parsed.planTimes)
        assertEquals(original.type, parsed.type)
        assertEquals(original.targetType, parsed.targetType)
        assertEquals(original.content, parsed.content)
    }

    @Test
    fun parseTasksToleratesBrokenInputAndSkipsTasksWithoutId() {
        assertTrue(ScheduledTaskSettings.parseTasks(null).isEmpty())
        assertTrue(ScheduledTaskSettings.parseTasks("").isEmpty())
        assertTrue(ScheduledTaskSettings.parseTasks("not-json").isEmpty())
        assertTrue(ScheduledTaskSettings.parseTasks("""[{"type":0},{"id":"task_1","type":0}]""").single().id == "task_1")
    }
}
