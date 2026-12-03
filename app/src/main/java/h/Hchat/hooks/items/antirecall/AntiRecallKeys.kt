package h.Hchat.hooks.items.antirecall

/**
 * 撤回记录的纯计算部分：把一次撤回事件映射成稳定的查询/存储键。
 *
 * 单独抽出来便于 Gradle 单测覆盖（不依赖 Android/微信对象），也避免
 * 业务类里出现多份"用哪些 id 去查原消息"的隐式约定。
 */
internal object AntiRecallKeys {
    /**
     * 一次撤回可能携带三个 id：原消息 svrId、被撤回消息的 originSvrId、撤回 sysmsg 的 newMsgId。
     * 按固定顺序去重、只保留正数，调用方按顺序查库。
     */
    fun lookupIds(svrId: Long, originSvrId: Long, newMsgId: Long): List<Long> =
        linkedSetOf(originSvrId, svrId, newMsgId).filter { it > 0L }

    /** 存储键固定为 `<talker>:<id>`；一定包含 svrId 本身。 */
    fun recallKeys(talker: String, svrId: Long, originSvrId: Long, newMsgId: Long): Set<String> {
        val keys = lookupIds(svrId, originSvrId, newMsgId).mapTo(linkedSetOf()) { "$talker:$it" }
        if (svrId > 0L) keys.add("$talker:$svrId")
        return keys
    }

    fun encode(talker: String, id: Long): String = "$talker:$id"
}
