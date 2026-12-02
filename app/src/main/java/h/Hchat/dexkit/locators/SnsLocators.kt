package h.Hchat.dexkit.locators

import h.Hchat.hooks.core.FeatureContext
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Method

/**
 * 朋友圈（SNS）相关的 DexKit 定位。
 *
 * 只负责"按锚点找候选并解析成 Method"，参数/返回类型等业务判定由调用方传入的
 * [accept] 决定；定位失败返回 null，不抛异常。
 */
internal object SnsLocators {
    /** 朋友圈 Improve 时间线 MVVM 列表类名。 */
    const val IMPROVE_MVVM_LIST_CLASS = "com.tencent.mm.plugin.mvvmlist.MvvmList"

    fun findSnsTimelineQueryMethods(context: FeatureContext): List<Method> =
        methods(
            context,
            MethodMatcher().usingEqStrings("rawQuery", "com.tencent.mm.plugin.sns.storage.SnsSqliteDB")
        )

    fun findMethodsByStrings(context: FeatureContext, vararg strings: String): List<Method> =
        methods(context, MethodMatcher().usingStrings(strings.toList()))

    fun findMethodsByExactStrings(context: FeatureContext, vararg strings: String): List<Method> =
        methods(context, MethodMatcher().usingEqStrings(*strings))

    fun findFirstMethod(
        context: FeatureContext,
        matcher: MethodMatcher,
        accept: (Method) -> Boolean
    ): Method? = methods(context, matcher).firstOrNull(accept)

    fun findEnableFlutterSnsPage(context: FeatureContext, accept: (Method) -> Boolean): Method? =
        methods(
            context,
            MethodMatcher().usingEqStrings(
                "enableFlutterSNSPage",
                "com.tencent.mm.plugin.sns.router.SnsRouter"
            )
        ).firstOrNull(accept)

    fun findImprovePageQuery(context: FeatureContext, accept: (Method) -> Boolean): Method? =
        methods(
            context,
            MethodMatcher().usingStrings("getPageList key:", "getSeqDownLimit", "getSeqUpLimit")
        ).filter(accept).singleOrNull()

    fun findImproveTimelineRefresh(context: FeatureContext, accept: (Method) -> Boolean): Method? =
        methods(
            context,
            MethodMatcher().declaredClass(IMPROVE_MVVM_LIST_CLASS).usingStrings("submitRefreshAll")
        ).filter(accept).singleOrNull()

    fun findTimelineLocalReload(context: FeatureContext, accept: (Method) -> Boolean): Method? =
        methods(
            context,
            MethodMatcher().usingStrings("onNotifyChange", "SnsTimeLineVendingAdapter")
        ).filter(accept).singleOrNull()

    fun findDeleteCallback(context: FeatureContext, accept: (Method) -> Boolean): Method? =
        methods(
            context,
            MethodMatcher().usingStrings("delete by server", "onItemDelClick:")
        ).firstOrNull(accept)

    fun findUserQuery(context: FeatureContext, accept: (Method) -> Boolean): Method? =
        methods(
            context,
            MethodMatcher().usingStrings(
                "getCursorByUserName",
                "com.tencent.mm.plugin.sns.storage.SnsInfoStorage"
            )
        ).filter(accept).singleOrNull()

    fun findUserQueryPredicate(context: FeatureContext, accept: (Method) -> Boolean): Method? =
        methods(context, MethodMatcher().usingStrings("getCDAboveIncludeSeq"))
            .filter(accept).singleOrNull()

    fun findTimelineQuery(context: FeatureContext, accept: (Method) -> Boolean): Method? =
        methods(
            context,
            MethodMatcher().usingStrings(
                "getCursorForTimeLine",
                "select *,rowid from SnsInfo  where  (sourceType & 2 != 0 ) "
            )
        ).filter(accept).singleOrNull()

    private fun methods(context: FeatureContext, matcher: MethodMatcher): List<Method> =
        DexLocate.guard(
            "SnsLocators",
            context.dexKitBridge().findMethod(
                FindMethod().apply { matcher(matcher) }
            )
        ).mapNotNull { data ->
            runCatching { data.getMethodInstance(context.hostClassLoader()) }.getOrNull()
        }
}
