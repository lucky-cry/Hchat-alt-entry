package h.Hchat.hooks.items.hchatextra

/** 消息详情附加/重试/颜色监听队列。 */
internal object MessageDetailsListenerQueues {
    val attach = MessageDetailsAttachQueue()
    val retry = MessageDetailsPreDrawQueue()
    val color = MessageDetailsPreDrawQueue()
}
