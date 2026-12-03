package h.Hchat.hooks.items.payment.transfer

/**
 * 自动收款拒绝规则：禁收时段、白/黑名单、金额条件、关键词。
 * 抽成纯函数便于单测与排查（返回 null 表示允许收款）。
 */
internal object TransferRejectPolicy {
    data class Input(
        val quiet: Boolean,
        val listMode: Int,
        val payer: String,
        val talker: String,
        val group: Boolean,
        val whitelist: String,
        val blacklist: String,
        val amountEnabled: Boolean,
        val amountCondition: Int,
        val amountLimitRaw: String,
        val amountAction: Int,
        val amount: Double,
        val keywordMode: Int,
        val keywords: String,
        val content: String
    )

    fun reason(input: Input): String? {
        if (input.quiet) return "当前处于禁收时段"
        when (input.listMode) {
            1 -> {
                val allowed = idInList(input.payer, input.whitelist) ||
                    (input.group && idInList(input.talker, input.whitelist))
                if (!allowed) return "非白名单"
            }
            2 -> {
                val blocked = idInList(input.payer, input.blacklist) ||
                    (input.group && idInList(input.talker, input.blacklist))
                if (blocked) return "黑名单"
            }
        }

        if (input.amountEnabled) {
            val limit = input.amountLimitRaw.toDoubleOrNull() ?: 0.0
            val matched = when (input.amountCondition) {
                0 -> input.amount > limit
                2 -> kotlin.math.abs(input.amount - limit) < 0.01
                else -> input.amount < limit
            }
            if (input.amountAction == 0 && matched) return "金额规则"
            if (input.amountAction == 1 && !matched) return "金额规则"
        }

        val hasKeyword = TransferMessageParser.containsKeywords(input.content, input.keywords)
        if (input.keywordMode == 1 && !hasKeyword) return "缺少关键词"
        if (input.keywordMode == 2 && hasKeyword) return "关键词规则"
        return null
    }

    private fun idInList(id: String?, value: String): Boolean {
        if (id.isNullOrBlank() || value.isBlank()) return false
        return value.split(',', '，', ';', '；', '\n').any { it.trim() == id }
    }
}
