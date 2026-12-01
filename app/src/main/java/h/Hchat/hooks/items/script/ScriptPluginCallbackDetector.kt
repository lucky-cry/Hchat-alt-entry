package h.Hchat.hooks.items.script

import bsh.Interpreter

internal data class CallbackFlags(
    val hasSendButton: Boolean,
    val hasLongSendButton: Boolean,
    val hasHandleMsg: Boolean,
    val hasOpenSettings: Boolean,
    val hasMemberChange: Boolean,
    val hasNewFriend: Boolean,
    val hasProtobufPacket: Boolean,
    val hasImageDownload: Boolean,
    val hasVideoDownload: Boolean,
    val hasFinderMediaDownload: Boolean
) {
    fun merge(other: CallbackFlags): CallbackFlags {
        return CallbackFlags(
            hasSendButton || other.hasSendButton,
            hasLongSendButton || other.hasLongSendButton,
            hasHandleMsg || other.hasHandleMsg,
            hasOpenSettings || other.hasOpenSettings,
            hasMemberChange || other.hasMemberChange,
            hasNewFriend || other.hasNewFriend,
            hasProtobufPacket || other.hasProtobufPacket,
            hasImageDownload || other.hasImageDownload,
            hasVideoDownload || other.hasVideoDownload,
            hasFinderMediaDownload || other.hasFinderMediaDownload
        )
    }
}

internal object ScriptPluginCallbackDetector {
    private val functionName = Regex("[A-Za-z_][A-Za-z0-9_]*")

    fun detect(scriptText: String): CallbackFlags {
        val sendButton = scriptHasCallback(scriptText, "onClickSendBtn", "useOnClickSendBtn")
        val longSendButton = scriptHasCallback(
            scriptText,
            "onLongClickSendBtn",
            "useOnLongClickSendBtn"
        )
        val handleMsg = scriptHasCallback(scriptText, "onHandleMsg", "useOnHandleMsg")
        val openSettings = scriptHasCallback(scriptText, "openSettings", "useOpenSettings")
        val memberChange = scriptHasCallback(scriptText, "onMemberChange", "useOnMemberChange")
        val newFriend = scriptHasCallback(scriptText, "onNewFriend", "useOnNewFriend")
        val protobufPacket = scriptHasCallback(scriptText, "onProtobufPacket", "useOnProtobufPacket")
        val imageDownload = scriptHasCallback(scriptText, "onImageDownload", "useOnImageDownload")
        val videoDownload = scriptDeclaresCallback(scriptText, "onVideoDownload") ||
            scriptUsesCallback(scriptText, "onVideoDownload", "useOnVideoDownload")
        val finderMediaDownload = scriptDeclaresCallback(scriptText, "onFinderMediaDownload") ||
            scriptUsesCallback(scriptText, "onFinderMediaDownload", "useOnFinderMediaDownload")
        return CallbackFlags(
            sendButton,
            longSendButton,
            handleMsg,
            openSettings,
            memberChange,
            newFriend,
            protobufPacket,
            imageDownload,
            videoDownload,
            finderMediaDownload
        )
    }

    fun detect(interpreter: Interpreter): CallbackFlags {
        val methods = runCatching {
            interpreter.nameSpace.methods.map { it.name }.toSet()
        }.getOrDefault(emptySet())
        return CallbackFlags(
            hasSendButton = "onClickSendBtn" in methods,
            hasLongSendButton = "onLongClickSendBtn" in methods,
            hasHandleMsg = "onHandleMsg" in methods,
            hasOpenSettings = "openSettings" in methods,
            hasMemberChange = "onMemberChange" in methods,
            hasNewFriend = "onNewFriend" in methods,
            hasProtobufPacket = "onProtobufPacket" in methods,
            hasImageDownload = "onImageDownload" in methods,
            hasVideoDownload = "onVideoDownload" in methods,
            hasFinderMediaDownload = "onFinderMediaDownload" in methods
        )
    }

    fun wrapper(callbackName: String, methodName: String): String {
        require(functionName.matches(methodName)) { "非法函数名: $methodName" }
        require(callbackName != methodName) { "回调别名不能指向自身: $callbackName" }
        return when (callbackName) {
            "onLoad" -> "void onLoad() { $methodName(); }"
            "onUnload" -> "void onUnload() { $methodName(); }"
            "openSettings" -> "void openSettings() { $methodName(); }"
            "onClickSendBtn" -> "boolean onClickSendBtn(String text) { return Boolean.TRUE.equals($methodName(text)); }"
            "onLongClickSendBtn" -> "boolean onLongClickSendBtn(String text) { return Boolean.TRUE.equals($methodName(text)); }"
            "onHandleMsg" -> "void onHandleMsg(Object msg) { $methodName(msg); }"
            "onImageDownload" -> "void onImageDownload(Object msg, String imagePath, String talker, String senderWxid) { $methodName(msg, imagePath, talker, senderWxid); }"
            "onVideoDownload" -> "void onVideoDownload(Object msg, String videoPath, String talker, String senderWxid) { $methodName(msg, videoPath, talker, senderWxid); }"
            "onFinderMediaDownload" -> "void onFinderMediaDownload(Object msg, String mediaPath, String talker, String senderWxid) { $methodName(msg, mediaPath, talker, senderWxid); }"
            "onMemberChange" -> "void onMemberChange(String type, String groupWxid, String userWxid, String userName) { $methodName(type, groupWxid, userWxid, userName); }"
            "onNewFriend" -> "void onNewFriend(String wxid, String ticket, int scene) { $methodName(wxid, ticket, scene); }"
            "onProtobufPacket" -> "void onProtobufPacket(Object packet) { $methodName(packet); }"
            else -> throw IllegalArgumentException("不支持的回调名: $callbackName")
        }
    }

    fun isMissingCallbackError(throwable: Throwable, callbackName: String): Boolean {
        val message = buildString {
            append(throwable.message.orEmpty())
            throwable.cause?.message?.let {
                append('\n')
                append(it)
            }
        }
        if (!message.contains(callbackName, ignoreCase = true)) return false
        return message.contains("Command not found", ignoreCase = true) ||
            message.contains("undefined", ignoreCase = true) ||
            message.contains("not found", ignoreCase = true)
    }

    private fun scriptHasCallback(scriptText: String, callbackName: String, aliasName: String): Boolean {
        return Regex("""\b${Regex.escape(callbackName)}\s*\(""").containsMatchIn(scriptText)
            || Regex("""\b${Regex.escape(aliasName)}\s*\(""").containsMatchIn(scriptText)
            || Regex("""\buseCallback\s*\(\s*["']${Regex.escape(callbackName)}["']\s*,""").containsMatchIn(scriptText)
    }

    private fun scriptDeclaresCallback(scriptText: String, callbackName: String): Boolean {
        val escapedName = Regex.escape(callbackName)
        return Regex(
            """(?m)^\s*(?:(?:public|protected|private|static|final|synchronized)\s+)*""" +
                """(?:void|boolean|byte|short|int|long|float|double|char|String|Object|""" +
                """[A-Za-z_][A-Za-z0-9_.$]*(?:\s*<[^;{}()\n]+>)?(?:\s*\[\])?)""" +
                """\s+$escapedName\s*\("""
        ).containsMatchIn(scriptText)
    }

    private fun scriptUsesCallback(scriptText: String, callbackName: String, aliasName: String): Boolean {
        return Regex("""\b${Regex.escape(aliasName)}\s*\(""").containsMatchIn(scriptText)
            || Regex("""\buseCallback\s*\(\s*["']${Regex.escape(callbackName)}["']\s*,""")
                .containsMatchIn(scriptText)
    }
}
