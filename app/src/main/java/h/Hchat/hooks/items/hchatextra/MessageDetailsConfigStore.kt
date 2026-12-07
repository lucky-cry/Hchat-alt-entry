package h.Hchat.hooks.items.hchatextra

import android.content.SharedPreferences
import android.graphics.Color
import h.Hchat.hooks.items.hideavatar.HideChatAvatarSettings
import java.time.format.DateTimeFormatter

private val MESSAGE_DETAILS_TOKEN_PATTERN = Regex("\\$\\{([A-Za-z][A-Za-z0-9]*)\\}|\\$([A-Za-z][A-Za-z0-9]*)")
private val DEFAULT_MESSAGE_DETAILS_TIME_FORMATTER =
    DateTimeFormatter.ofPattern(HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_TIME_FORMAT)
private val MESSAGE_DETAILS_COLOR_KEYS = setOf(
    HchatExtraSettings.KEY_MESSAGE_DETAILS_LIGHT_BG,
    HchatExtraSettings.KEY_MESSAGE_DETAILS_LIGHT_TEXT,
    HchatExtraSettings.KEY_MESSAGE_DETAILS_DARK_BG,
    HchatExtraSettings.KEY_MESSAGE_DETAILS_DARK_TEXT
)
private val MESSAGE_DETAILS_LAYOUT_KEYS = setOf(
    HchatExtraSettings.KEY_MESSAGE_DETAILS_TEXT_SIZE,
    HchatExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_LEFT,
    HchatExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_TOP,
    HchatExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_RIGHT,
    HchatExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_BOTTOM
)
private val MESSAGE_DETAILS_REBIND_KEYS = MESSAGE_DETAILS_LAYOUT_KEYS + setOf(
    HchatExtraSettings.KEY_MESSAGE_DETAILS,
    HchatExtraSettings.KEY_MESSAGE_DETAILS_FORMAT,
    HchatExtraSettings.KEY_MESSAGE_DETAILS_TIME_FORMAT,
    HchatExtraSettings.KEY_MESSAGE_DETAILS_CLICK
)
private val MESSAGE_DETAILS_CONFIG_KEYS = MESSAGE_DETAILS_COLOR_KEYS + MESSAGE_DETAILS_REBIND_KEYS + setOf(
    HchatExtraSettings.KEY_MESSAGE_DETAILS
)

internal object MessageDetailsConfigStore {
    val colorKeys = MESSAGE_DETAILS_COLOR_KEYS
    val rebindKeys = MESSAGE_DETAILS_REBIND_KEYS
    val configKeys = MESSAGE_DETAILS_CONFIG_KEYS
    val tokenPattern = MESSAGE_DETAILS_TOKEN_PATTERN

    fun read(prefs: SharedPreferences): MessageDetailsConfig {
        val format = prefs.getString(
            HchatExtraSettings.KEY_MESSAGE_DETAILS_FORMAT,
            HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_FORMAT
        ).orEmpty().ifBlank { HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_FORMAT }
        val timePattern = prefs.getString(
            HchatExtraSettings.KEY_MESSAGE_DETAILS_TIME_FORMAT,
            HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_TIME_FORMAT
        ).orEmpty().ifBlank { HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_TIME_FORMAT }
        val timeFormatter = runCatching { DateTimeFormatter.ofPattern(timePattern) }
            .getOrDefault(DEFAULT_MESSAGE_DETAILS_TIME_FORMATTER)
        val lightText = prefs.getString(
            HchatExtraSettings.KEY_MESSAGE_DETAILS_LIGHT_TEXT,
            HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_LIGHT_TEXT
        ).orEmpty()
        val darkText = prefs.getString(
            HchatExtraSettings.KEY_MESSAGE_DETAILS_DARK_TEXT,
            HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_DARK_TEXT
        ).orEmpty()
        val lightBg = prefs.getString(
            HchatExtraSettings.KEY_MESSAGE_DETAILS_LIGHT_BG,
            HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_LIGHT_BG
        ).orEmpty()
        val darkBg = prefs.getString(
            HchatExtraSettings.KEY_MESSAGE_DETAILS_DARK_BG,
            HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_DARK_BG
        ).orEmpty()
        return MessageDetailsConfig(
            enabled = prefs.getBoolean(
                HchatExtraSettings.KEY_MESSAGE_DETAILS,
                HchatExtraSettings.DEFAULT_MESSAGE_DETAILS
            ),
            format = format,
            tokens = MESSAGE_DETAILS_TOKEN_PATTERN.findAll(format)
                .map { match -> match.groups[1]?.value ?: match.groups[2]?.value.orEmpty() }
                .toSet(),
            timeFormatter = timeFormatter,
            textSizeSp = prefs.getInt(
                HchatExtraSettings.KEY_MESSAGE_DETAILS_TEXT_SIZE,
                HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_TEXT_SIZE
            ).coerceIn(
                HchatExtraSettings.MESSAGE_DETAILS_TEXT_SIZE_MIN,
                HchatExtraSettings.MESSAGE_DETAILS_TEXT_SIZE_MAX
            ).toFloat(),
            marginLeftDp = margin(prefs, HchatExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_LEFT, HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_HORIZONTAL),
            marginTopDp = margin(prefs, HchatExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_TOP, HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_VERTICAL),
            marginRightDp = margin(prefs, HchatExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_RIGHT, HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_HORIZONTAL),
            marginBottomDp = margin(prefs, HchatExtraSettings.KEY_MESSAGE_DETAILS_MARGIN_BOTTOM, HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_MARGIN_VERTICAL),
            lightTextColor = resolveColor(lightText, HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_LIGHT_TEXT, darkText, HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_DARK_TEXT, Color.RED),
            darkTextColor = resolveColor(darkText, HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_DARK_TEXT, lightText, HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_LIGHT_TEXT, Color.RED),
            lightBgColor = resolveColor(lightBg, HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_LIGHT_BG, darkBg, HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_DARK_BG, Color.TRANSPARENT),
            darkBgColor = resolveColor(darkBg, HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_DARK_BG, lightBg, HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_LIGHT_BG, Color.TRANSPARENT)
        )
    }

    fun migrate(prefs: SharedPreferences) {
        if (!prefs.contains(HchatExtraSettings.KEY_MESSAGE_DETAILS_FORMAT)) return
        val stored = prefs.getString(HchatExtraSettings.KEY_MESSAGE_DETAILS_FORMAT, null)
        if (stored == HchatExtraSettings.LEGACY_MESSAGE_DETAILS_FORMAT) {
            prefs.edit()
                .putString(HchatExtraSettings.KEY_MESSAGE_DETAILS_FORMAT, HchatExtraSettings.DEFAULT_MESSAGE_DETAILS_FORMAT)
                .apply()
        }
    }

    private fun margin(prefs: SharedPreferences, key: String, default: Int): Int =
        prefs.getInt(key, default).coerceIn(
            HchatExtraSettings.MESSAGE_DETAILS_MARGIN_MIN,
            HchatExtraSettings.MESSAGE_DETAILS_MARGIN_MAX
        )

internal data class MessageDetailsConfig(
    val enabled: Boolean,
    val format: String,
    val tokens: Set<String>,
    val timeFormatter: DateTimeFormatter,
    val textSizeSp: Float,
    val marginLeftDp: Int,
    val marginTopDp: Int,
    val marginRightDp: Int,
    val marginBottomDp: Int,
    val lightTextColor: Int,
    val darkTextColor: Int,
    val lightBgColor: Int,
    val darkBgColor: Int
)

private fun resolveColor(
    currentValue: String,
    currentDefault: String,
    alternateValue: String,
    alternateDefault: String,
    fallback: Int
): Int {
    val currentColor = parseColor(currentValue)
    val alternateColor = parseColor(alternateValue)
    val currentIsDefault = isSameColor(currentValue, currentDefault)
    val alternateIsDefault = isSameColor(alternateValue, alternateDefault)
    return when {
        currentColor != null && !currentIsDefault -> currentColor
        alternateColor != null && !alternateIsDefault -> alternateColor
        currentColor != null -> currentColor
        alternateColor != null -> alternateColor
        else -> fallback
    }
}

private fun isSameColor(value: String, other: String): Boolean {
    val color = parseColor(value)
    val otherColor = parseColor(other)
    return color != null && otherColor != null && color == otherColor
}
private fun parseColor(value: String): Int? {
    return runCatching { Color.parseColor(value.trim()) }.getOrNull()
}
}
