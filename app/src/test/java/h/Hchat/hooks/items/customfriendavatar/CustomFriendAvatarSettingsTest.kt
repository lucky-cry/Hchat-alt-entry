package h.Hchat.hooks.items.customfriendavatar

import android.content.Context
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 自定义头像设置回归：默认值与运行时的应用范围判定必须一致。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CustomFriendAvatarSettingsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        CustomFriendAvatarSettings.preferences(context).edit().clear().commit()
    }

    @After
    fun tearDown() {
        CustomFriendAvatarSettings.preferences(context).edit().clear().commit()
    }

    @Test
    fun scopeDefaultsMatchSettingsUi() {
        assertTrue(CustomFriendAvatarSettings.DEFAULT_SCOPE)
        assertTrue(CustomFriendAvatarSettings.DEFAULT_MENU)
        CustomFriendAvatarSettings.preferences(context).edit()
            .putBoolean(CustomFriendAvatarSettings.KEY_ENABLE, true)
            .commit()
        assertTrue(CustomFriendAvatarSettings.scopeEnabled(context, AvatarSurface.CHAT))
        assertTrue(CustomFriendAvatarSettings.scopeEnabled(context, AvatarSurface.CONVERSATION))
        assertTrue(CustomFriendAvatarSettings.scopeEnabled(context, AvatarSurface.OTHER))
        assertTrue(CustomFriendAvatarSettings.scopeEnabled(context, AvatarSurface.CONTACTS))
        assertTrue(CustomFriendAvatarSettings.scopeEnabled(context, AvatarSurface.PROFILE))
        assertTrue(CustomFriendAvatarSettings.scopeEnabled(context, AvatarSurface.MOMENTS))
    }

    @Test
    fun masterSwitchGatesEveryScope() {
        CustomFriendAvatarSettings.preferences(context).edit()
            .putBoolean(CustomFriendAvatarSettings.KEY_ENABLE, false)
            .commit()
        assertFalse(CustomFriendAvatarSettings.scopeEnabled(context, AvatarSurface.CHAT))
        assertFalse(CustomFriendAvatarSettings.notificationsEnabled(context))
        assertFalse(CustomFriendAvatarSettings.conversationMenuEnabled(context))

        CustomFriendAvatarSettings.preferences(context).edit()
            .putBoolean(CustomFriendAvatarSettings.KEY_ENABLE, true)
            .commit()
        assertTrue(CustomFriendAvatarSettings.scopeEnabled(context, AvatarSurface.CHAT))
        assertTrue(CustomFriendAvatarSettings.notificationsEnabled(context))
        assertTrue(CustomFriendAvatarSettings.conversationMenuEnabled(context))
    }

    @Test
    fun explicitScopeOffIsRespected() {
        CustomFriendAvatarSettings.preferences(context).edit()
            .putBoolean(CustomFriendAvatarSettings.KEY_ENABLE, true)
            .putBoolean(CustomFriendAvatarSettings.KEY_CHAT, false)
            .commit()
        assertFalse(CustomFriendAvatarSettings.scopeEnabled(context, AvatarSurface.CHAT))
        assertTrue(CustomFriendAvatarSettings.scopeEnabled(context, AvatarSurface.CONVERSATION))
    }
}
