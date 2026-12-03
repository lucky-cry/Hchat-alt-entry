package h.Hchat.dexkit;

import android.content.SharedPreferences;

import java.lang.reflect.Constructor;

/**
 * 发文本消息定位的纯逻辑：构造器形状选择与定位缓存版本判定。
 *
 * 从 DexFinder 抽出，便于 Gradle 单测覆盖（不再依赖源码切片脚本）。
 */
public final class SendTextLocatorSupport {
    public static final String KEY_VERSION = "send.text.locator.version";
    public static final String KEY_RESOLVED = "locator.send.text.resolved";
    public static final String VERSION = "1";

    private SendTextLocatorSupport() {
    }

    /** 优先 6 参（带 msgSource），退回 5 参；sourceArgsType 只接受 long/Object。 */
    public static Constructor<?> findSendTextConstructor(Class<?> owner, Class<?> sourceArgsType) {
        if (owner == null || (sourceArgsType != long.class && sourceArgsType != Object.class)) return null;
        Constructor<?> six = DexFinderCtors.findByExactTypes(owner, String.class, String.class,
                int.class, int.class, sourceArgsType, String.class);
        if (six != null) return six;
        return DexFinderCtors.findByExactTypes(owner, String.class, String.class,
                int.class, int.class, sourceArgsType);
    }

    /** 缓存里的构造器是否仍与当前类形状一致（防止缓存过期后误用旧构造器）。 */
    public static boolean isRequestApiValid(Class<?> messageClass,
                                            Constructor<?> longCtor,
                                            Constructor<?> objectCtor) {
        if (messageClass == null) return false;
        return (longCtor != null && longCtor.equals(findSendTextConstructor(messageClass, long.class)))
                || (objectCtor != null && objectCtor.equals(findSendTextConstructor(messageClass, Object.class)));
    }

    /** 版本、resolved 标记与类形状都匹配才算缓存可用。 */
    public static boolean isCacheCurrent(SharedPreferences prefs, boolean apiValid) {
        return prefs != null
                && VERSION.equals(prefs.getString(KEY_VERSION, ""))
                && prefs.getBoolean(KEY_RESOLVED, false)
                && apiValid;
    }

    /** 写入缓存：只有"已定位且当前形状仍然有效"才记版本，否则清空版本避免复用旧构造器。 */
    public static void saveCache(SharedPreferences.Editor editor, boolean locatorResolved, boolean apiValid) {
        if (editor == null) return;
        boolean resolved = locatorResolved && apiValid;
        editor.putBoolean(KEY_RESOLVED, resolved);
        editor.putString(KEY_VERSION, resolved ? VERSION : "");
    }
}
