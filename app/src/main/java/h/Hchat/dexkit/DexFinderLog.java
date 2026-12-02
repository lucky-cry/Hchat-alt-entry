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
    static void logMissingCritical(DexFinder finder) {
        if (finder.addMsgClasses == null || finder.addMsgClasses.isEmpty()) {
            h.Hchat.utils.HLog.e("[Hchat:DexFinder]" + " AddMsg类未找到");
        }
        if (finder.receiveLuckyMoneyClass == null) {
            h.Hchat.utils.HLog.e("[Hchat:DexFinder]" + " 收红包类未找到");
        }
        if (finder.openLuckyMoneyClass == null) {
            h.Hchat.utils.HLog.e("[Hchat:DexFinder]" + " 拆红包类未找到");
        }
        if (finder.netQueueClass == null) {
            h.Hchat.utils.HLog.e("[Hchat:DexFinder]" + " 网络队列类未找到");
        }
        if (finder.sendTextMsgClass == null) {
            h.Hchat.utils.HLog.e("[Hchat:DexFinder]" + " 文本发送类未找到");
        }
        if (finder.sqliteDbWrapperClass == null) {
            h.Hchat.utils.HLog.e("[Hchat:DexFinder]" + " 数据库wrapper未找到");
        }
            if (finder.chatPageStartMethod == null
                    || finder.chatPageFragmentEnterMethod == null
                    || finder.chatPageFragmentExitMethod == null) {
                h.Hchat.utils.HLog.e("[Hchat:DexFinder]" + " 聊天页API方法未找到: start="
                        + DexFinderLog.methodName(finder.chatPageStartMethod)
                        + " fragmentEnter=" + DexFinderLog.methodName(finder.chatPageFragmentEnterMethod)
                        + " fragmentExit=" + DexFinderLog.methodName(finder.chatPageFragmentExitMethod));
        }
    }

}
