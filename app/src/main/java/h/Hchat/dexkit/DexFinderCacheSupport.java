package h.Hchat.dexkit;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/** DexFinder 缓存重置时的反射字段清理。 */
final class DexFinderCacheSupport {
    private DexFinderCacheSupport() {
    }

    static void clearLocatorFields(DexFinder finder) {
        for (Field field : DexFinder.class.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (Modifier.isStatic(modifiers) || Modifier.isFinal(modifiers)) continue;
            try {
                Class<?> type = field.getType();
                if (type == Method.class || type == Constructor.class || type == Class.class) {
                    field.setAccessible(true);
                    field.set(finder, null);
                } else if (List.class.isAssignableFrom(type)) {
                    field.setAccessible(true);
                    field.set(finder, new ArrayList<>());
                } else if (type == boolean.class
                        && !"resolvedAll".equals(field.getName())
                        && !"cacheLoadAttempted".equals(field.getName())) {
                    field.setAccessible(true);
                    field.setBoolean(finder, false);
                }
            } catch (Throwable e) {
                h.Hchat.utils.HLog.wRateLimited(
                        "dex.clearLocator." + field.getName(),
                        "[Hchat:DexFinder]" + " 清理缓存字段失败: " + field.getName() + " " + e.getMessage(), e);
            }
        }
    }
}
