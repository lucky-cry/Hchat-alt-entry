package h.Hchat.hooks.items.messageforward

import android.app.Activity
import android.content.Intent
import android.view.View
import h.Hchat.hooks.api.model.WeChatMessageTypes
import java.lang.ref.WeakReference

internal data class MessageBinding(
    val nativeMessage: Any,
    val activity: WeakReference<Activity>? = null,
    val view: WeakReference<View>? = null
)

internal data class MomentsPreparation(
    val intent: Intent? = null,
    val error: String = ""
)

internal data class FavoriteShareData(
    val type: Int,
    val text: String,
    val path: String?
)

internal data class LabelTargets(
    val title: String,
    val summary: String,
    val targetIds: List<String>
)

internal const val MENU_TITLE = "转发[H]"
internal const val MULTI_MOMENTS_MENU_ITEM_ID = 0x48434d50
internal const val MULTI_MOMENTS_MENU_TITLE = "转发到朋友圈[H]"
internal const val FAVORITE_FORWARD_MENU_ITEM_ID = 0x48434641
internal const val FAVORITE_FORWARD_MENU_TITLE = "转发[H]"
internal const val FAVORITE_CLICK_DEDUP_MS = 1_500L
internal const val SNS_FORWARD_MENU_TITLE = "转发[H]"
internal const val SNS_UPLOAD_ACTIVITY = "com.tencent.mm.plugin.sns.ui.SnsUploadUI"
internal const val MAX_MOMENTS_IMAGES = 9
internal val MOMENTS_VIDEO_TYPES = setOf(WeChatMessageTypes.VIDEO, 62)
