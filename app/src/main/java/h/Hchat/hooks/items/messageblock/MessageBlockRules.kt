package h.Hchat.hooks.items.messageblock

import h.Hchat.hooks.api.model.WeChatMessage
import h.Hchat.hooks.api.model.WeChatMessageTypes
import h.Hchat.hooks.api.model.WeChatParsedMessage
import java.util.Locale

internal object MessageBlockRules {

    data class BlockDecision(val blocked: Boolean, val reason: String)

    fun shouldBlock(settings: MessageBlockSettings, parsed: WeChatParsedMessage): Boolean =
        decide(settings, parsed).blocked

    /** 返回命中结果与可 grep 的原因，便于排查"为什么被/没被屏蔽"。 */
    fun decide(settings: MessageBlockSettings, parsed: WeChatParsedMessage): BlockDecision {
        val talker = parsed.talker
        val sender = parsed.sender
        if (talker.isBlank() || sender.isBlank()) return BlockDecision(false, "empty-key")
        if (parsed.selfWxId.isNotBlank() && sender == parsed.selfWxId) {
            return BlockDecision(false, "self-message")
        }

        val message = buildMessage(parsed)
        val templates = settings.templates().filter { it.enabled }
        val templatesById = templates.associateBy { it.id }
        val bindings = settings.bindings()
        if (bindings.isNotEmpty()) {
            val matched = bindings.filter { settings.bindingMatches(it, parsed.talker, parsed.sender) }
            if (matched.isNotEmpty()) {
                if (matched.any { it.quickBlockAll }) {
                    return BlockDecision(true, "binding.quick-block-all")
                }
                val activeMatched = matched.filter { it.enabled }
                if (activeMatched.isEmpty()) return BlockDecision(false, "binding.disabled")
                if (activeMatched.any(::bindingOverridesDefault)) {
                    if (activeMatched.any {
                            it.action == MessageBlockSettings.ACTION_EXCLUDE &&
                                bindingScopeActive(it, templatesById)
                        }) return BlockDecision(false, "binding.exclude")
                    val blockBindings = activeMatched.filter { it.action == MessageBlockSettings.ACTION_BLOCK }
                    if (blockBindings.any {
                            it.customRules &&
                                shouldBlockBindingType(settings, it, parsed, message)
                        }) return BlockDecision(true, "binding.custom")
                    val boundTemplates = blockBindings
                        .filter { !it.customRules }
                        .flatMap { it.templateIds }
                        .mapNotNull { templatesById[it] }
                        .distinctBy { it.id }
                    val blocked = boundTemplates.any { shouldBlockTemplateType(settings, it, parsed, message) }
                    return BlockDecision(
                        blocked,
                        if (blocked) "binding.template" else "binding.no-effective-rule"
                    )
                }
                // Empty historical/list-picker rows have no rule of their own and follow the default rule.
            }
        }
        val defaultRule = when {
            message.isOfficialAccount() -> settings.defaultOfficialRule()
            message.isGroupChat() -> settings.defaultGroupRule()
            else -> settings.defaultPrivateRule()
        }
        val defaultName = when {
            message.isOfficialAccount() -> "official"
            message.isGroupChat() -> "group"
            else -> "private"
        }
        if (defaultRule.enabled) {
            val blocked = shouldBlockDefaultRule(settings, defaultRule, templatesById, parsed, message)
            return BlockDecision(blocked, if (blocked) "default." + defaultName else "default." + defaultName + ".no-match")
        }
        if (templates.isEmpty()) return BlockDecision(false, "no-rule")
        if (templates.any { templateExcludes(settings, it, parsed) }) {
            return BlockDecision(false, "template.excluded")
        }
        val blocked = templates.any { shouldApplyLegacyTemplate(settings, it, parsed, message) }
        return BlockDecision(blocked, if (blocked) "template.legacy" else "no-rule")
    }

    fun buildMessage(parsed: WeChatParsedMessage): WeChatMessage {
        return WeChatMessage.fromTransient(
            parsed.talker,
            parsed.sender,
            parsed.content,
            if (parsed.createTimeSeconds > 0L) parsed.createTimeSeconds * 1000L else System.currentTimeMillis(),
            false,
            parsed.type,
            parsed.msgSvrId,
            parsed.msgSource,
            parsed.selfWxId
        )
    }

    fun templateExcludes(
        settings: MessageBlockSettings,
        template: MessageBlockTemplate,
        parsed: WeChatParsedMessage
    ): Boolean {
        return settings.targetListMatches(template.excludes, parsed.talker, parsed.sender) ||
            settings.groupMemberListMatches(template.excludeGroupMembers, parsed.talker, parsed.sender)
    }

    fun shouldApplyLegacyTemplate(
        settings: MessageBlockSettings,
        template: MessageBlockTemplate,
        parsed: WeChatParsedMessage,
        message: WeChatMessage
    ): Boolean {
        val inScope = if (template.mode == MessageBlockSettings.MODE_ALL) {
            true
        } else {
            settings.targetListMatches(template.targets, parsed.talker, parsed.sender) ||
                settings.groupMemberListMatches(template.targetGroupMembers, parsed.talker, parsed.sender)
        }
        if (!inScope) return false
        return shouldBlockTemplateType(settings, template, parsed, message)
    }

    fun shouldBlockTemplateType(
        settings: MessageBlockSettings,
        template: MessageBlockTemplate,
        parsed: WeChatParsedMessage,
        message: WeChatMessage
    ): Boolean {
        return shouldBlockRuleType(settings, template.typeAll, template.types, template.textKeywords, parsed, message)
    }

    fun shouldBlockBindingType(
        settings: MessageBlockSettings,
        binding: MessageBlockBinding,
        parsed: WeChatParsedMessage,
        message: WeChatMessage
    ): Boolean {
        return shouldBlockRuleType(settings, binding.typeAll, binding.types, binding.textKeywords, parsed, message)
    }

    fun shouldBlockDefaultRule(
        settings: MessageBlockSettings,
        rule: MessageBlockDefaultRule,
        templatesById: Map<String, MessageBlockTemplate>,
        parsed: WeChatParsedMessage,
        message: WeChatMessage
    ): Boolean {
        if (rule.customRules) {
            return shouldBlockRuleType(settings, rule.typeAll, rule.types, rule.textKeywords, parsed, message)
        }
        return rule.templateIds
            .mapNotNull { templatesById[it] }
            .distinctBy { it.id }
            .any { shouldBlockTemplateType(settings, it, parsed, message) }
    }

    fun shouldBlockRuleType(
        settings: MessageBlockSettings,
        typeAll: Boolean,
        types: Set<String>,
        textKeywords: String,
        parsed: WeChatParsedMessage,
        message: WeChatMessage
    ): Boolean {
        if (typeAll) {
            return !isTextLikeMessage(message) ||
                settings.keywordMatches(textRuleContent(parsed, message), textKeywords)
        }
        if (isTextLikeMessage(message) &&
            !settings.keywordMatches(textRuleContent(parsed, message), textKeywords)
        ) return false
        return types.any { typeTokenMatches(it.lowercase(Locale.US), message) }
    }

    fun isTextLikeMessage(message: WeChatMessage): Boolean {
        if (message.isText()) return true
        if (!message.isQuote()) return false
        return runCatching { message.getQuoteMsg()?.title?.isNotBlank() == true }
            .getOrDefault(false)
    }

    fun textRuleContent(parsed: WeChatParsedMessage, message: WeChatMessage): String {
        if (!message.isQuote()) return parsed.content
        return runCatching { message.getQuoteMsg()?.title.orEmpty() }
            .getOrDefault("")
            .ifBlank { parsed.content }
    }

    fun bindingScopeActive(
        binding: MessageBlockBinding,
        templatesById: Map<String, MessageBlockTemplate>
    ): Boolean {
        if (binding.customRules) return true
        return binding.templateIds.any { templatesById.containsKey(it) }
    }

    fun bindingOverridesDefault(binding: MessageBlockBinding): Boolean {
        return binding.action == MessageBlockSettings.ACTION_EXCLUDE ||
            binding.customRules ||
            binding.templateIds.isNotEmpty()
    }

    fun typeTokenMatches(token: String, message: WeChatMessage): Boolean {
        return when {
            token == MessageBlockSettings.TYPE_TEXT || token == "文字" || token == "文本" -> isTextLikeMessage(message)
            token == MessageBlockSettings.TYPE_QUOTE || token == "引用" || token == "引用消息" -> message.isQuote()
            token == MessageBlockSettings.TYPE_IMAGE || token == "图片" -> message.isImage()
            token == MessageBlockSettings.TYPE_VIDEO || token == "视频" || token == "小视频" -> message.isVideo()
            token == MessageBlockSettings.TYPE_VOICE || token == "语音" -> message.isVoice()
            token == MessageBlockSettings.TYPE_LINK || token == "链接" || token == "文章" || token == "文章/链接" || token == "文件" -> message.isLink() || message.isFile() || message.isNote()
            token == MessageBlockSettings.TYPE_MUSIC || token == "音乐" -> message.isMusic()
            token == MessageBlockSettings.TYPE_MINI_PROGRAM || token == "miniprogram" || token == "小程序" -> message.isMiniProgram()
            token == MessageBlockSettings.TYPE_CARD || token == "名片" -> message.isShareCard()
            token == MessageBlockSettings.TYPE_EMOJI || token == "表情" || token == "动画表情" -> message.isEmoji()
            token == MessageBlockSettings.TYPE_RED_PACKET || token == "redpacket" || token == "红包" -> message.isRedPacket()
            token == MessageBlockSettings.TYPE_TRANSFER || token == "转账" -> message.isTransfer()
            token == MessageBlockSettings.TYPE_VOIP || token == "通话" || token == "视频/语音聊天" || token == "视频语音聊天" || token == "视频聊天" || token == "语音聊天" -> message.isVoip()
            token == MessageBlockSettings.TYPE_LOCATION || token == "位置" || token == "地图" || token == "地图位置" -> message.isLocation()
            token == MessageBlockSettings.TYPE_SYSTEM || token == "系统" -> message.isSystem()
            token == MessageBlockSettings.TYPE_PAT || token == "拍一拍" -> message.isPat()
            token == MessageBlockSettings.TYPE_VIDEO_NUMBER || token == "视频号" || token == "视频号链接" -> message.isVideoNumberVideo()
            token == MessageBlockSettings.TYPE_UNKNOWN || token == "未知" || token == "未知类型" || token == "其他" -> !isKnownMessageType(message)
            token == "app" || token == "appmsg" -> WeChatMessageTypes.normalize(message.type) == WeChatMessageTypes.APP
            else -> false
        }
    }

    fun isKnownMessageType(message: WeChatMessage): Boolean {
        return isTextLikeMessage(message) ||
            message.isQuote() ||
            message.isImage() ||
            message.isVideo() ||
            message.isVoice() ||
            message.isLink() ||
            message.isFile() ||
            message.isNote() ||
            message.isMusic() ||
            message.isMiniProgram() ||
            message.isShareCard() ||
            message.isEmoji() ||
            message.isRedPacket() ||
            message.isTransfer() ||
            message.isVoip() ||
            message.isLocation() ||
            message.isSystem() ||
            message.isPat() ||
            message.isVideoNumberVideo()
    }
}
