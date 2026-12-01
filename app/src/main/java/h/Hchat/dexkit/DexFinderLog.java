package h.Hchat.dexkit;

import java.lang.reflect.Method;

/** DexFinder 的轻量日志格式化。 */
final class DexFinderLog {
    private DexFinderLog() {
    }

    static String methodName(Method method) {
        if (method == null) return "null";
        return method.getDeclaringClass().getName() + "#" + method.getName();
    }

    static String className(Class<?> clazz) {
        return clazz != null ? clazz.getName() : "null";
    }

    static void detail(boolean verbose, String message) {
        if (verbose) {
            h.Hchat.utils.HLog.e("[Hchat:DexFinder] " + message);
        }
    }
}
