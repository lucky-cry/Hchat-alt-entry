package h.Hchat.hooks.items.autoreply

import h.Hchat.hooks.api.core.WeChatApis
import h.Hchat.hooks.api.message.WeChatMessageObserveApi
import java.util.regex.Pattern

/** 自动回复目标、触发条件与关键词匹配。 */
internal object AutoReplyRuleMatcher {
    fun targetMatches(
        rule: AutoReplyRule,
        ctx: MessageContext,
        message: WeChatMessageObserveApi.ObservedMessage
    ): Boolean {
        if (rule.excludedIds.contains(ctx.talker) ||
            rule.excludedIds.contains(ctx.sender) ||
            (ctx.group && rule.excludedIds.contains("${ctx.talker}/${ctx.sender}"))
        ) return false
        if (ctx.group && (
                rule.excludedGroupMembers.contains(ctx.sender) ||
                    rule.excludedGroupMembers.contains("${ctx.talker}/${ctx.sender}")
                )
        ) return false
        if (rule.targetMode == AutoReplySettings.TARGET_SPECIFIC) {
            return includedTargetMatches(rule, ctx)
        }
        return when (rule.targetMode) {
            AutoReplySettings.TARGET_PRIVATE -> !ctx.group && !isOfficialTalker(message, ctx.talker)
            AutoReplySettings.TARGET_GROUP -> ctx.group
            AutoReplySettings.TARGET_OFFICIAL -> isOfficialTalker(message, ctx.talker)
            else -> true
        }
    }

    fun isOfficialTalker(
        message: WeChatMessageObserveApi.ObservedMessage,
        talker: String
    ): Boolean {
        return message.isOfficialAccount() ||
            talker.startsWith("gh_", ignoreCase = true) ||
            talker.endsWith("@app", ignoreCase = true) ||
            talker.equals("newsapp", ignoreCase = true)
    }

    fun shouldSkipMessage(message: WeChatMessageObserveApi.ObservedMessage): Boolean {
        if (message.isSend()) return true
        val selfWxId = WeChatApis.contact().account()?.selfWxId().orEmpty()
        if (selfWxId.isBlank()) return message.source != "message_db"
        return message.sender.equals(selfWxId, ignoreCase = true) ||
            message.getSendTalker().equals(selfWxId, ignoreCase = true)
    }

    fun includedTargetMatches(rule: AutoReplyRule, ctx: MessageContext): Boolean {
        val targetIds = rule.targetIds.filter { isValidTargetId(it) }.toSet()
        val includedMembers = rule.includedGroupMembers.filter { isValidTargetId(it) }.toSet()
        return targetIds.contains(ctx.talker) ||
            (!ctx.group && targetIds.contains(ctx.sender)) ||
            (ctx.group && targetIds.contains("${ctx.talker}/${ctx.sender}")) ||
            (ctx.group && includedMembers.contains("${ctx.talker}/${ctx.sender}")) ||
            (ctx.group && includedMembers.contains(ctx.sender))
    }

    fun isValidTargetId(value: String): Boolean {
        return value.split('/').all { part ->
            val id = part.trim()
            id.isNotEmpty() && !id.contains("@@")
        }
    }

    fun triggerMatches(rule: AutoReplyRule, ctx: MessageContext, isPat: Boolean): Boolean {
        if (ctx.group) {
            if (rule.atTrigger == AutoReplySettings.AT_ME && !ctx.atMe) return false
            if (rule.atTrigger == AutoReplySettings.AT_ALL && !ctx.atAll) return false
        } else if (rule.atTrigger != AutoReplySettings.AT_NONE) {
            return false
        }
        if (rule.patTrigger == AutoReplySettings.PAT_ME && !ctx.patMe) return false
        return rule.patTrigger != AutoReplySettings.PAT_ME || isPat
    }

    fun keywordMatches(
        rule: AutoReplyRule,
        content: String,
        isText: Boolean,
        isPat: Boolean
    ): Boolean {
        if (isPat && rule.patTrigger == AutoReplySettings.PAT_ME) return true
        val keyword = rule.keyword
        return when (rule.matchType) {
            AutoReplySettings.MATCH_ANY -> !isText ||
                splitKeywords(rule.excludedKeywords).none { content.contains(it) }
            AutoReplySettings.MATCH_EXACT -> isText && splitKeywords(keyword).any { content == it }
            AutoReplySettings.MATCH_REGEX -> isText &&
                runCatching { Pattern.compile(keyword).matcher(content).find() }.getOrDefault(false)
            else -> isText && splitKeywords(keyword).any { content.contains(it) || it.isBlank() }
        }
    }

    private fun splitKeywords(value: String): List<String> =
        value.split('|', '，', ',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
}
