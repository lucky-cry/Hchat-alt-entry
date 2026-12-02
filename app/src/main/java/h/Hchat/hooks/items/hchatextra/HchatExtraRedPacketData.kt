package h.Hchat.hooks.items.hchatextra

import org.json.JSONObject

/** 红包 JSON 标题补全。 */
internal object HchatExtraRedPacketData {
    fun processRedPacketJson(json: JSONObject) {
        val totalAmount = json.optInt("totalAmount", 0)
        val totalNum = json.optInt("totalNum", 0)
        val recNum = json.optInt("recNum", 0)
        val recAmount = json.optInt("recAmount", 0)
        if (totalAmount <= 0 && totalNum <= 0) return
        val remaining = (totalAmount - recAmount) / 100.0
        val title = buildString {
            append("金额:").append(recAmount / 100.0).append('/').append(totalAmount / 100.0).append("元\n")
            append("数量:").append(recNum).append('/').append(totalNum)
            if (remaining > 0.0) append("\n剩余:").append(remaining).append("元")
        }
        json.put("headTitle", title)
    }
}
