package h.Hchat.hooks.items.voicecountdown

/** 语音播放倒计时的纯逻辑：剩余秒数计算与文案，便于单测。 */
internal object VoiceCountdownModel {
    /** 只看不超过该时长的音频，避免把音乐/视频也当成语音。 */
    const val MAX_VOICE_DURATION_MS = 60_000

    fun looksLikeVoice(durationMs: Int, sourcePath: String?): Boolean {
        if (durationMs <= 0) return false
        val path = sourcePath?.lowercase().orEmpty()
        if (path.isNotEmpty()) {
            val voicePath = path.contains("voice2") || path.contains("/voice/") ||
                path.endsWith(".amr") || path.endsWith(".silk") || path.contains(".amr.") ||
                path.contains(".silk.") || path.contains("_voice")
            if (voicePath) return durationMs <= MAX_VOICE_DURATION_MS
        }
        return durationMs <= MAX_VOICE_DURATION_MS
    }

    /** 剩余毫秒数（未开始播放时返回总时长，播放结束返回 0）。 */
    fun remainingMillis(elapsedMs: Long, durationMs: Int): Long {
        if (durationMs <= 0) return 0L
        return (durationMs - elapsedMs.coerceAtLeast(0L)).coerceIn(0L, durationMs.toLong())
    }

    /** 倒计时文案：剩余 0 秒时显示 0″，其余向上取整，避免出现比实际少的错觉。 */
    fun formatRemaining(remainingMillis: Long): String {
        val seconds = if (remainingMillis <= 0L) 0L else (remainingMillis + 999L) / 1000L
        return "剩余 " + seconds + "″"
    }
}
