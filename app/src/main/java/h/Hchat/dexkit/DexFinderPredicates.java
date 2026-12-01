package h.Hchat.dexkit;

import android.content.Context;

import java.lang.reflect.Method;

import h.Hchat.utils.KavaReflector;

/** DexFinder 中常用的方法形状判定。 */
final class DexFinderPredicates {
    private DexFinderPredicates() {
    }

    static boolean isSendFileAppMsgMethod(Method method) {
        if (method == null || method.getReturnType() != int.class) return false;
        if (!KavaReflector.isStatic(method)) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 6
                && "com.tencent.mm.opensdk.modelmsg.WXMediaMessage".equals(params[0].getName())
                && params[1] == String.class
                && params[2] == String.class
                && params[3] == String.class
                && (params[4] == int.class || params[4] == Integer.class)
                && params[5] == String.class;
    }

    static boolean isSendXmlAppMsgMethod(Method method) {
        if (method == null || method.getReturnType() == void.class) return false;
        if (!"android.util.Pair".equals(method.getReturnType().getName())) return false;
        if (!KavaReflector.isStatic(method)) return false;
        Class<?>[] params = method.getParameterTypes();
        if (params.length != 10 && params.length != 12) return false;
        if (params[0].isPrimitive()) return false;
        return params[1] == String.class
                && params[2] == String.class
                && params[3] == String.class
                && params[4] == String.class
                && params[5] == byte[].class
                && params[6] == String.class
                && params[7] == String.class
                && params[8] == String.class
                && ((params.length == 10 && (params[9] == long.class || params[9] == Long.class))
                || (params.length == 12
                && !params[9].isPrimitive()
                && (params[10] == boolean.class || params[10] == Boolean.class)
                && params[11] == String.class));
    }

    static boolean isSendVideoMethod(Method method) {
        if (method == null || method.getReturnType() != void.class) return false;
        Class<?>[] params = method.getParameterTypes();
        if (params.length < 13) return false;
        return params[0] == Context.class
                && params[1] == String.class
                && params[2] == String.class
                && params[3] == String.class
                && (params[4] == int.class || params[4] == Integer.class)
                && (params[5] == int.class || params[5] == Integer.class)
                && (params[7] == boolean.class || params[7] == Boolean.class)
                && (params[8] == boolean.class || params[8] == Boolean.class)
                && params[9] == String.class
                && params[10] == String.class;
    }

    static boolean isAppMsgParseMethod(Method method, Class<?> appMsgClass) {
        if (method == null || appMsgClass == null) return false;
        if (!KavaReflector.isStatic(method)) return false;
        if (method.getReturnType() != appMsgClass) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 1 && params[0] == String.class;
    }

}
