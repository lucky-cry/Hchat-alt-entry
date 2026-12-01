package h.Hchat.hooks.items.hchatextra

import android.view.View
import android.widget.RelativeLayout
import android.widget.TextView
import java.lang.reflect.Field
import java.lang.reflect.Method

internal data class MessageDetailsBinding(
    val root: View,
    val nativeTimeLabel: TextView?,
    val holder: Any,
    val container: View?,
    val nativeMessage: Any?,
    val details: MessageDetails
)

internal data class MessageDetailsBindState(
    val holder: Any?,
    val root: View? = null,
    var message: Any? = null
)

internal data class AvatarDetailsAnchor(
    val parent: RelativeLayout,
    val positionView: View,
    val hidden: Boolean
)

internal data class MessageAccessorKey(
    val type: Class<*>,
    val getter: String,
    val primaryField: String,
    val fallbackField: String
)

internal data class MessageAccessor(
    val getter: Method?,
    val primaryField: Field?,
    val fallbackField: Field?
)

internal data class MessageDetails(
    val type: Int,
    val id: Long,
    val serverId: Long,
    val talker: String,
    val sender: String,
    val content: String,
    val body: String,
    val msgSource: String,
    val atUserList: String,
    val nativeClassName: String,
    val createTime: Long,
    val isSelf: Boolean
)
