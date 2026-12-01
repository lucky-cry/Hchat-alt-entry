package h.Hchat.dexkit;

import java.lang.reflect.Method;
import java.util.Collection;

import h.Hchat.utils.KavaReflector;

/** 网络队列类形状判定。 */
final class DexFinderQueue {
    private DexFinderQueue() {
    }

    static Class<?> findFirstLikelyQueueClass(
            Collection<Class<?>> candidates,
            Class<?> receive,
            Class<?> receiveUnion,
            Class<?> open,
            Class<?> openUnion
    ) {
        for (Class<?> cl : candidates) {
            if (isQueueClassCandidate(cl, receive, receiveUnion, open, openUnion)) return cl;
        }
        return null;
    }

    static boolean isQueueClassCandidate(
            Class<?> cl,
            Class<?> receive,
            Class<?> receiveUnion,
            Class<?> open,
            Class<?> openUnion
    ) {
        if (cl != null && "com.tencent.mm.modelbase.s1".equals(cl.getName())) return true;
        return cl != null && isVerifiedQueueClassCandidate(cl, receive, receiveUnion, open, openUnion);
    }

    static int countQueueShapedMethods(Class<?> cl) {
        if (cl == null) return 0;
        int score = 0;
        try {
            Class<?> cur = cl;
            while (cur != null && cur != Object.class) {
                for (Method method : KavaReflector.declaredMethods(cur)) {
                    String name = method.getName();
                    if ("equals".equals(name) || "hashCode".equals(name) || "toString".equals(name)
                            || "wait".equals(name) || "notify".equals(name) || "notifyAll".equals(name)
                            || "cancel".equals(name) || "<init>".equals(name)) continue;
                    Class<?>[] params = method.getParameterTypes();
                    if (params == null || (params.length != 1 && params.length != 2)) continue;
                    if (params.length == 2 && params[1] != int.class && params[1] != Integer.class) continue;
                    Class<?> first = params[0];
                    if (first == null || first.isPrimitive() || first == String.class
                            || first == Object.class || first.isArray()) continue;
                    Class<?> rt = method.getReturnType();
                    if (rt == boolean.class || rt == Boolean.class || rt == int.class
                            || rt == Integer.class) score++;
                }
                cur = cur.getSuperclass();
            }
        } catch (Throwable ignored) {
        }
        return score;
    }

    static boolean isNetworkRequestType(Class<?> type) {
        if (type == null || type.isPrimitive()) return false;
        try {
            Method getType = KavaReflector.findMethodRecursive(type, "getType");
            if (getType != null && getType.getParameterTypes().length == 0) {
                return getType.getReturnType() == int.class || getType.getReturnType() == Integer.class;
            }
            getType = type.getDeclaredMethod("getType");
            return getType.getParameterTypes().length == 0
                    && (getType.getReturnType() == int.class
                    || getType.getReturnType() == Integer.class);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean isVerifiedQueueClassCandidate(
            Class<?> cl,
            Class<?> receive,
            Class<?> receiveUnion,
            Class<?> open,
            Class<?> openUnion
    ) {
        return cl != null && (hasSendMethodForRequests(cl, receive, receiveUnion, open, openUnion)
                || hasQueueLikeDispatchMethod(cl));
    }

    private static boolean hasSendMethodForRequests(
            Class<?> cl,
            Class<?> receive,
            Class<?> receiveUnion,
            Class<?> open,
            Class<?> openUnion
    ) {
        return hasSendMethodForRequest(cl, receive)
                || hasSendMethodForRequest(cl, receiveUnion)
                || hasSendMethodForRequest(cl, open)
                || hasSendMethodForRequest(cl, openUnion);
    }

    private static boolean hasSendMethodForRequest(Class<?> cl, Class<?> requestClass) {
        if (cl == null || requestClass == null) return false;
        try {
            for (Method method : KavaReflector.declaredMethods(cl)) {
                String name = method.getName();
                if ("equals".equals(name) || "hashCode".equals(name) || "toString".equals(name)
                        || "wait".equals(name) || "notify".equals(name) || "notifyAll".equals(name)
                        || "cancel".equals(name)) continue;
                Class<?>[] params = method.getParameterTypes();
                if (params == null || (params.length != 1 && params.length != 2)) continue;
                if (params.length == 2 && params[1] != int.class && params[1] != Integer.class) continue;
                Class<?> first = params[0];
                if (first == null || first.isPrimitive() || first == String.class || first == Object.class) continue;
                if (!first.isAssignableFrom(requestClass) && !requestClass.isAssignableFrom(first)) continue;
                Class<?> rt = method.getReturnType();
                if (rt == boolean.class || rt == Boolean.class || rt == int.class
                        || rt == Integer.class || rt == void.class) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    static boolean hasQueueLikeDispatchMethod(Class<?> cl) {
        if (cl == null) return false;
        try {
            for (Method method : KavaReflector.declaredMethods(cl)) {
                String name = method.getName();
                if (!"dispatch".equals(name) && !"add".equals(name) && !"send".equals(name)
                        && !"g".equals(name) && !"h".equals(name)
                        && !"i".equals(name) && !"j".equals(name)) continue;
                Class<?>[] params = method.getParameterTypes();
                if (params == null || (params.length != 1 && params.length != 2)) continue;
                if (params.length == 2 && params[1] != int.class && params[1] != Integer.class) continue;
                Class<?> first = params[0];
                if (first == null || first.isPrimitive() || first == String.class || first == Object.class) continue;
                if (!isNetworkRequestType(first)
                        && !"com.tencent.mm.modelbase.n1".equals(first.getName())) continue;
                Class<?> rt = method.getReturnType();
                if (rt == boolean.class || rt == Boolean.class || rt == int.class
                        || rt == Integer.class || rt == void.class) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
