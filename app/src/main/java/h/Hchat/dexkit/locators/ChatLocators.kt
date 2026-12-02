package h.Hchat.dexkit.locators

import h.Hchat.hooks.core.FeatureContext
import h.Hchat.utils.KavaReflector
import org.luckypray.dexkit.query.FindClass
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.ClassMatcher
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Method

/** 聊天列表/消息行相关的 DexKit 定位。 */
internal object ChatLocators {
    fun findMethodsByStrings(context: FeatureContext, vararg strings: String): List<Method> =
        methods(context, MethodMatcher().usingStrings(strings.toList()))

    fun findMethodsByExactStrings(context: FeatureContext, vararg strings: String): List<Method> =
        methods(context, MethodMatcher().usingEqStrings(*strings))

    fun findMethodDataByExactStrings(
        context: FeatureContext,
        vararg strings: String
    ): List<MethodData> =
        methodData(context, MethodMatcher().usingEqStrings(*strings))

    fun findMethodDataByStrings(
        context: FeatureContext,
        vararg strings: String
    ): List<MethodData> =
        methodData(context, MethodMatcher().usingStrings(strings.toList()))

    /** 聊天消息行绑定入口（MicroMsg.MvvmChattingItem [onBindView]）。 */
    fun findChattingItemBindMethods(context: FeatureContext): List<Method> =
        methods(
            context,
            MethodMatcher().usingStrings(listOf("MicroMsg.MvvmChattingItem", "[onBindView]"))
        )

    /** 指定类内的模糊字符串查询。 */
    fun findMethodsInClassByStrings(
        context: FeatureContext,
        className: String,
        strings: List<String>
    ): List<Method> =
        methods(
            context,
            MethodMatcher().apply {
                declaredClass(className)
                usingStrings(strings)
            }
        )

    /** 指定类内的精确字符串查询。 */
    fun findMethodsInClassByExactStrings(
        context: FeatureContext,
        className: String,
        vararg strings: String
    ): List<Method> =
        methods(
            context,
            MethodMatcher().apply {
                declaredClass(className)
                usingEqStrings(*strings)
            }
        )

    fun findMethodDataInClassByExactStrings(
        context: FeatureContext,
        className: String,
        vararg strings: String
    ): List<MethodData> =
        methodData(
            context,
            MethodMatcher().apply {
                declaredClass(className)
                usingEqStrings(*strings)
            }
        )

    /** 可选方法名 + 字符串锚点的查询。 */
    fun findMethodsByNameAndStrings(
        context: FeatureContext,
        methodName: String?,
        vararg strings: String
    ): List<Method> =
        methods(
            context,
            MethodMatcher().apply {
                if (methodName != null) name(methodName)
                usingStrings(strings.toList())
            }
        )

    /** 微信布局创建入口（LayoutInflater.Factory2.onCreateView）。 */
    fun findLayoutInflaterFactoryCandidates(context: FeatureContext): List<Method> =
        methods(
            context,
            MethodMatcher().apply {
                name("onCreateView")
                returnType("android.view.View")
                paramTypes(
                    "java.lang.String",
                    "android.content.Context",
                    "android.util.AttributeSet"
                )
            }
        )

    /** 按类锚点找到类，再返回其声明方法。 */
    fun findMethodsFromClassAnchor(context: FeatureContext, anchor: String): List<Method> =
        context.dexKitBridge().findClass(
            FindClass().apply {
                matcher(ClassMatcher().apply { usingStrings(listOf(anchor)) })
            }
        ).asSequence()
            .mapNotNull { KavaReflector.loadClass(it.name, context.hostClassLoader()) }
            .flatMap { KavaReflector.declaredMethods(it).asSequence() }
            .toList()

    /** 表情收藏上限 getter（锚点 CustomEmojiMaxSize）。 */
    fun findEmojiLimitGetter(context: FeatureContext): List<MethodData> =
        methodData(
            context,
            MethodMatcher().name("a").paramCount(0)
                .returnType("int").usingEqStrings("CustomEmojiMaxSize")
        )

    /** 原生未读更新入口（updateUnreadByTalker / unReadMuteCount / atCount）。 */
    fun findUnreadUpdateMethods(context: FeatureContext): List<Method> =
        methods(
            context,
            MethodMatcher().usingEqStrings("updateUnreadByTalker %s", "unReadMuteCount", "atCount")
        )

    private fun methods(context: FeatureContext, matcher: MethodMatcher): List<Method> =
        methodData(context, matcher).mapNotNull { data ->
            runCatching { data.getMethodInstance(context.hostClassLoader()) }.getOrNull()
        }

    private fun methodData(context: FeatureContext, matcher: MethodMatcher): List<MethodData> =
        DexLocate.guard(
            "ChatLocators",
            context.dexKitBridge().findMethod(FindMethod().apply { matcher(matcher) })
        )
}
