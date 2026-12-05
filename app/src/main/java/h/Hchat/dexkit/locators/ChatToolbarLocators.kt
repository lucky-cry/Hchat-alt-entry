package h.Hchat.dexkit.locators

import h.Hchat.hooks.core.FeatureContext
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData

/**
 * 聊天工具栏所需的 AppPanel 定位。
 *
 * 微信的 “+” 面板网格由 AppPanel.initAppGrid() 生成，正常只在面板被布局（用户点 +）
 * 或 init() 延迟 1s 的 loadData() 时触发；后者会被同一进程里后建的 footer 取消。
 * 因此需要在聊天页打开后主动调用 initAppGrid()（参考 WeKit 的实现）。
 */
internal object ChatToolbarLocators {
    const val APP_PANEL_CLASS = "com.tencent.mm.pluginsdk.ui.chat.AppPanel"

    fun findInitAppGrid(context: FeatureContext): List<MethodData> =
        DexLocate.guard(
            "ChatToolbar.initAppGrid",
            context.dexKitBridge().findMethod(
                FindMethod().apply {
                    matcher(
                        MethodMatcher().apply {
                            usingEqStrings(listOf("MicroMsg.AppPanel", "initAppGrid()"))
                        }
                    )
                }
            )
        )

    /** initAppGrid 之前需要调用的同包测量方法（负责把宽高喂进面板测量器）。 */
    fun findAppPanelMeasurer(context: FeatureContext): List<MethodData> =
        DexLocate.guard(
            "ChatToolbar.appPanelMeasure",
            context.dexKitBridge().findMethod(
                FindMethod().apply {
                    matcher(
                        MethodMatcher().apply {
                            usingEqStrings(
                                listOf(
                                    "MicroMsg.AppPanel",
                                    "onMeasure width: %d, heigth:%d, isMeasured:%b, gridWidth:%d, gridHeight:%d"
                                )
                            )
                        }
                    )
                }
            )
        )
}
