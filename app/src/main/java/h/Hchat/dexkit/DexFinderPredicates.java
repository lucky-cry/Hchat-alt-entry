package h.Hchat.dexkit;

import android.content.Context;
import android.os.Bundle;
import android.util.Pair;
import android.database.Cursor;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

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

    static boolean isEmojiFilePathMethod(Method method) {
        if (method == null || method.getReturnType() != String.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return KavaReflector.isStatic(method)
                && params.length == 3
                && params[0] == String.class
                && params[1] == String.class
                && params[2] == String.class;
    }

    static boolean isEmojiDecodeDataMethod(Method method) {
        if (method == null || KavaReflector.isStatic(method) || method.getReturnType() != byte[].class) {
            return false;
        }
        Class<?>[] params = method.getParameterTypes();
        return params.length == 1
                && "com.tencent.mm.api.IEmojiInfo".equals(params[0].getName());
    }

    static Method findEmojiDecodeManagerGetter(Class<?> managerClass) {
        if (managerClass == null) return null;
        for (Method method : KavaReflector.declaredMethods(managerClass)) {
            if (KavaReflector.isStatic(method)
                    && method.getParameterTypes().length == 0
                    && method.getReturnType() == managerClass) {
                return method;
            }
        }
        return null;
    }

    static boolean isEmojiInfoClass(Class<?> clazz) {
        return clazz != null && "com.tencent.mm.storage.emotion.EmojiInfo".equals(clazz.getName());
    }

    static boolean isTransferQueryClass(Class<?> clazz) {
        if (clazz == null) return false;
        for (Constructor<?> ctor : KavaReflector.declaredConstructors(clazz)) {
            Class<?>[] p = ctor.getParameterTypes();
            if ((p.length == 5 || p.length == 6)
                    && p[0] == int.class && p[1] == String.class && p[2] == String.class
                    && p[3] == int.class && p[4] == String.class
                    && (p.length == 5 || p[5] == String.class)) return true;
        }
        return false;
    }

    static Method findTransferQueryResponseMethod(Class<?> clazz) {
        if (clazz == null) return null;
        for (Method method : KavaReflector.declaredMethods(clazz)) {
            if (isTransferQueryResponseMethod(method, clazz)) return method;
        }
        return null;
    }

    static boolean isTransferQueryResponseMethod(Method method, Class<?> owner) {
        if (method == null || owner == null || method.getDeclaringClass() != owner
                || java.lang.reflect.Modifier.isStatic(method.getModifiers())
                || method.getReturnType() != void.class) return false;
        Class<?>[] p = method.getParameterTypes();
        return p.length == 3 && p[0] == int.class && p[1] == String.class
                && "org.json.JSONObject".equals(p[2].getName());
    }

    static boolean isStaticNoArgStringMethod(Method method) {
        return method != null
                && KavaReflector.isStatic(method)
                && method.getReturnType() == String.class
                && method.getParameterTypes().length == 0;
    }

    static boolean isSendFileAttachPathMethod(Method method) {
        if (method == null || method.getReturnType() != String.class) return false;
        if (!KavaReflector.isStatic(method)) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 3
                && params[0] == String.class
                && params[1] == String.class
                && params[2] == String.class;
    }

    static boolean isEmojiManagerSendMethod(Method method) {
        if (method == null || method.getReturnType() != boolean.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 5
                && Context.class.isAssignableFrom(params[0])
                && params[1] == String.class
                && params[2] == String.class
                && "com.tencent.mm.plugin.msg.MsgIdTalker".equals(params[3].getName())
                && (params[4] == int.class || params[4] == Integer.class);
    }

    static boolean isIntClass(Class<?> clazz) {
        return clazz == int.class || clazz == Integer.class;
    }

    static boolean isLongClass(Class<?> clazz) {
        return clazz == long.class || clazz == Long.class;
    }

    static boolean isVerifyUserClass(Class<?> clazz) {
        if (clazz == null) return false;
        if (!hasVerifyUserCtor(clazz)) return false;
        try {
            Method type = KavaReflector.findMethodRecursive(clazz, "getType");
            if (type == null) return false;
            Class<?>[] params = type.getParameterTypes();
            return params.length == 0
                    && (type.getReturnType() == int.class || type.getReturnType() == Integer.class);
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean hasVerifyUserCtor(Class<?> clazz) {
        if (clazz == null) return false;
        for (Constructor<?> ctor : KavaReflector.declaredConstructors(clazz)) {
            Class<?>[] params = ctor.getParameterTypes();
            if (params.length == 4
                    && isIntClass(params[0])
                    && params[1] == String.class
                    && params[2] == String.class
                    && isIntClass(params[3])) {
                return true;
            }
            if (params.length == 6
                    && isIntClass(params[0])
                    && params[1] == String.class
                    && params[2] == String.class
                    && isIntClass(params[3])
                    && params[4] == String.class
                    && isIntClass(params[5])) {
                return true;
            }
            if (params.length == 8
                    && isIntClass(params[0])
                    && params[1] == String.class
                    && params[2] == String.class
                    && isIntClass(params[3])
                    && params[4] == String.class
                    && isIntClass(params[5])
                    && List.class.isAssignableFrom(params[6])) {
                return true;
            }
        }
        return false;
    }

    static boolean hasTransferOperationCtor(Class<?> clazz) {
        if (clazz == null) return false;
        for (Constructor<?> ctor : KavaReflector.declaredConstructors(clazz)) {
            if (isTransferOperationCtorTypes(ctor.getParameterTypes())) return true;
        }
        return false;
    }

    static boolean isTransferOperationCtorTypes(Class<?>[] params) {
        if (params == null || params.length < 6
                || params[0] != String.class
                || params[1] != String.class
                || !isIntClass(params[2])
                || params[3] != String.class
                || params[4] != String.class
                || !isIntClass(params[5])) {
            return false;
        }
        if (params.length == 9) {
            return params[6] == String.class
                    && isIntClass(params[7])
                    && Map.class.isAssignableFrom(params[8]);
        }
        if (params.length == 10) {
            return params[6] == String.class
                    && params[7] == String.class
                    && isIntClass(params[8])
                    && Map.class.isAssignableFrom(params[9]);
        }
        if (params.length == 11) {
            return params[6] == String.class
                    && isIntClass(params[7])
                    && Map.class.isAssignableFrom(params[8])
                    && isLongClass(params[9])
                    && params[10] == String.class;
        }
        if (params.length == 12) {
            boolean full58 = params[6] == String.class
                    && params[7] == String.class
                    && isIntClass(params[8])
                    && Map.class.isAssignableFrom(params[9])
                    && isLongClass(params[10])
                    && params[11] == String.class;
            boolean short66 = params[6] == String.class
                    && isIntClass(params[7])
                    && Map.class.isAssignableFrom(params[8])
                    && isLongClass(params[9])
                    && params[10] == String.class
                    && params[11] == String.class;
            return full58 || short66;
        }
        if (params.length == 13) {
            boolean full66 = params[6] == String.class
                    && params[7] == String.class
                    && isIntClass(params[8])
                    && Map.class.isAssignableFrom(params[9])
                    && isLongClass(params[10])
                    && params[11] == String.class
                    && params[12] == String.class;
            boolean short68 = params[6] == String.class
                    && isIntClass(params[7])
                    && params[8] == String.class
                    && Map.class.isAssignableFrom(params[9])
                    && isLongClass(params[10])
                    && params[11] == String.class
                    && params[12] == String.class;
            return full66 || short68;
        }
        if (params.length == 14) {
            return params[6] == String.class
                    && params[7] == String.class
                    && isIntClass(params[8])
                    && params[9] == String.class
                    && Map.class.isAssignableFrom(params[10])
                    && isLongClass(params[11])
                    && params[12] == String.class
                    && params[13] == String.class;
        }
        return false;
    }

    static boolean isSendImageMethod(Method method) {
        if (method == null || method.getReturnType() != void.class) return false;
        Class<?>[] params = method.getParameterTypes();
        if (params.length < 8) return false;
        return params[0] == Context.class
                && params[1] == String.class
                && params[2] == String.class
                && (params[3] == int.class || params[3] == Integer.class)
                && params[4] == String.class
                && params[5] == String.class;
    }

    static boolean isServiceGetterMethod(Method method) {
        if (method == null || !KavaReflector.isStatic(method)) {
            return false;
        }
        Class<?>[] params = method.getParameterTypes();
        return params.length == 1
                && params[0] == Class.class
                && method.getReturnType() != void.class;
    }

    static boolean isImageBestPathMethod(Method method) {
        if (method == null || KavaReflector.isStatic(method) || method.getReturnType() != String.class) {
            return false;
        }
        Class<?>[] params = method.getParameterTypes();
        return params.length == 1
                && params[0].getName().startsWith("com.tencent.mm.storage.");
    }

    static boolean isImageStorageGetter(Method method, Class<?> storageClass) {
        return method != null
                && storageClass != null
                && KavaReflector.isStatic(method)
                && method.getParameterTypes().length == 0
                && method.getReturnType() == storageClass;
    }

    static boolean isImageTokenPathMethod(Method method) {
        if (method == null || KavaReflector.isStatic(method) || method.getReturnType() != String.class) {
            return false;
        }
        Class<?>[] params = method.getParameterTypes();
        return params.length == 2
                && params[0] == String.class
                && (params[1] == boolean.class || params[1] == Boolean.class);
    }

    static boolean isVoiceStartRecordMethod(Method method) {
        if (method == null || method.getReturnType() != String.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return KavaReflector.isStatic(method)
                && params.length == 2
                && params[0] == String.class
                && params[1] == String.class;
    }

    static boolean isVoiceFullPathMethod(Method method) {
        if (method == null || method.getReturnType() != String.class) return false;
        Class<?>[] params = method.getParameterTypes();
        if (params.length == 2) {
            return KavaReflector.isStatic(method)
                    && params[0] == String.class
                    && (params[1] == boolean.class || params[1] == Boolean.class);
        }
        return params.length == 3
                && !params[0].isPrimitive()
                && params[1] == String.class
                && (params[2] == boolean.class || params[2] == Boolean.class);
    }

    static boolean isVoiceFinishRecordMethod(Method method) {
        if (method == null || method.getReturnType() != boolean.class) return false;
        if (!KavaReflector.isStatic(method)) return false;
        Class<?>[] params = method.getParameterTypes();
        if (params.length < 3 || params.length > 5) return false;
        if (params.length >= 4 && !params[3].getName().startsWith("com.tencent.mm.storage.")) return false;
        if (params.length == 5 && params[4] != String.class) return false;
        return params[0] == String.class
                && (params[1] == int.class || params[1] == Integer.class)
                && (params[2] == int.class || params[2] == Integer.class);
    }

    static boolean isVoiceMessagePathMethod(Method method) {
        if (method == null || KavaReflector.isStatic(method)
                || java.lang.reflect.Modifier.isAbstract(method.getModifiers())
                || method.getReturnType() != String.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 3
                && params[0].getName().startsWith("com.tencent.mm.storage.")
                && params[1] == String.class
                && params[2] == boolean.class;
    }

    static boolean isKotlinFlowReturn(Method method) {
        if (method == null || method.getReturnType() == null) return false;
        String name = method.getReturnType().getName();
        return name != null && name.startsWith("kotlinx.coroutines.flow.");
    }

    static boolean isContactCardXmlMethod(Method method) {
        if (method == null || !KavaReflector.isStatic(method)) return false;
        if (method.getReturnType() != String.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 2
                && params[0] == String.class
                && !params[1].isPrimitive();
    }

    static boolean isFavoriteServiceResolverMethod(Method method) {
        if (method == null || !java.lang.reflect.Modifier.isStatic(method.getModifiers())) return false;
        Class<?>[] p = method.getParameterTypes();
        return p.length == 1 && p[0] == Class.class && method.getReturnType() != void.class;
    }

    static boolean isFavoriteStorageGetterMethod(Method method) {
        if (method == null || java.lang.reflect.Modifier.isStatic(method.getModifiers())) return false;
        return method.getParameterTypes().length == 0
                && method.getReturnType() != void.class
                && !method.getReturnType().isPrimitive();
    }

    static boolean isFavoriteListMethod(Method method) {
        if (method == null || java.lang.reflect.Modifier.isStatic(method.getModifiers())) return false;
        Class<?>[] p = method.getParameterTypes();
        return java.util.List.class.isAssignableFrom(method.getReturnType())
                && p.length == 5
                && p[0] == int.class
                && p[1] == int.class
                && java.util.List.class.isAssignableFrom(p[2])
                && java.util.Set.class.isAssignableFrom(p[3]);
    }

    static boolean isFavoriteListNextMethod(Method method) {
        if (method == null || java.lang.reflect.Modifier.isStatic(method.getModifiers())) return false;
        Class<?>[] p = method.getParameterTypes();
        return java.util.List.class.isAssignableFrom(method.getReturnType())
                && p.length == 5
                && p[0] == long.class
                && p[1] == int.class
                && java.util.List.class.isAssignableFrom(p[2])
                && java.util.Set.class.isAssignableFrom(p[3]);
    }

    static boolean isMsgDescTextMethod(Method method) {
        if (method == null) return false;
        if (method.getReturnType() != String.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 2 && params[0] == android.content.Context.class && params[1] == boolean.class;
    }

    static boolean isVideoPathMethod(Method method) {
        return method != null
                && method.getReturnType() == String.class
                && method.getParameterTypes().length == 1
                && method.getParameterTypes()[0] == String.class;
    }

    static boolean isContactMuteMethod(Method method) {
        if (method == null || !KavaReflector.isStatic(method)
                || method.getReturnType() != void.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 2
                && !params[0].isPrimitive()
                && params[1] == boolean.class;
    }

    static boolean isFavoriteItemConvertFromCursorMethod(Method method) {
        if (method == null || method.getReturnType() != void.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 1 && Cursor.class.isAssignableFrom(params[0]);
    }

    static boolean isFavoriteListCursorMethod(Method method) {
        if (method == null || !java.lang.reflect.Modifier.isStatic(method.getModifiers())) return false;
        Class<?>[] p = method.getParameterTypes();
        return method.getReturnType() == long.class
                && p.length == 3
                && p[0] == long.class
                && p[1] == int.class
                && p[2] == int.class;
    }

    static boolean isMessageClearBatchMethod(Method method) {
        if (method == null || !KavaReflector.isStatic(method) || method.getReturnType() != void.class) {
            return false;
        }
        Class<?>[] params = method.getParameterTypes();
        if (params.length != 2 && params.length != 3) return false;
        if (!java.util.List.class.isAssignableFrom(params[0]) || !params[1].isInterface()) return false;
        return params.length == 2 || params[2] == long.class;
    }

    static boolean isMessageClearByTalkerMethod(Method method, Method batchMethod) {
        if (method == null || batchMethod == null || !KavaReflector.isStatic(method)
                || method.getReturnType() != void.class
                || method.getDeclaringClass() != batchMethod.getDeclaringClass()) {
            return false;
        }
        Class<?>[] params = method.getParameterTypes();
        Class<?>[] batchParams = batchMethod.getParameterTypes();
        return (params.length == 2 || params.length == 3)
                && params[0] == String.class
                && params[1] == batchParams[1]
                && (params.length == 2 || params[2] == long.class);
    }

    static boolean isNativeNetSceneCandidate(Class<?> cl, int cgiId, Class<?> baseClass) {
        if (cl == null) return false;
        if (baseClass != null && !baseClass.isAssignableFrom(cl)) {
            return false;
        }
        try {
            Method method = KavaReflector.findMethodRecursive(cl, "getType");
            if (method != null && method.getParameterTypes().length == 0) {
                Object value = KavaReflector.invoke(method, KavaReflector.newInstance(KavaReflector.findConstructor(cl)));
                if (value instanceof Number && ((Number) value).intValue() == cgiId) return true;
            }
        } catch (Throwable ignored) {}
        try {
            for (Method method : KavaReflector.declaredMethods(cl)) {
                if (!"getType".equals(method.getName())) continue;
                if (method.getParameterTypes().length != 0) continue;
                if (method.getReturnType() == int.class || method.getReturnType() == Integer.class) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    static boolean isConversationDeleteMethod(Method method) {
        if (method == null || KavaReflector.isStatic(method) || method.getReturnType() != void.class) {
            return false;
        }
        Class<?> owner = method.getDeclaringClass();
        Class<?>[] params = method.getParameterTypes();
        return owner != null
                && owner.getName().startsWith("com.tencent.mm.storage.")
                && params.length == 1
                && params[0] == String.class;
    }

    static boolean isFavoriteGetMethod(Class<?> favoriteItemClass, Method method) {
        if (method == null || java.lang.reflect.Modifier.isStatic(method.getModifiers())) return false;
        Class<?>[] p = method.getParameterTypes();
        return p.length == 1 && p[0] == long.class
                && favoriteItemClass != null
                && favoriteItemClass.isAssignableFrom(method.getReturnType());
    }

    static boolean isFavoriteSendMethod(Class<?> favoriteItemClass, Method method) {
        if (method == null || !KavaReflector.isStatic(method) || method.getReturnType() != void.class) return false;
        Class<?>[] params = method.getParameterTypes();
        if (params.length == 6) {
            return Context.class.isAssignableFrom(params[0])
                    && params[1] == String.class
                    && params[2] == String.class
                    && params[3] == boolean.class
                    && favoriteItemClass != null
                    && (params[4].isAssignableFrom(favoriteItemClass)
                        || favoriteItemClass.isAssignableFrom(params[4]))
                    && Runnable.class.isAssignableFrom(params[5]);
        }
        return params.length == 5
                && Context.class.isAssignableFrom(params[0])
                && params[1] == String.class
                && params[2] == String.class
                && List.class.isAssignableFrom(params[3])
                && Runnable.class.isAssignableFrom(params[4]);
    }

    static boolean isFavoriteItemClass(Class<?> clazz) {
        if (clazz == null) return false;
        if (KavaReflector.findFieldRecursive(clazz, "field_localId") == null) return false;
        if (KavaReflector.findFieldRecursive(clazz, "field_type") == null) return false;
        if (KavaReflector.findFieldRecursive(clazz, "field_favProto") == null) return false;
        if (KavaReflector.findConstructor(clazz) == null) return false;
        return findFavoriteItemConvertFromCursorMethod(clazz) != null;
    }

    static Method findFavoriteItemConvertFromCursorMethod(Class<?> clazz) {
        if (clazz == null) return null;
        Method named = KavaReflector.findMethodRecursive(clazz, "convertFrom", Cursor.class);
        if (DexFinderPredicates.isFavoriteItemConvertFromCursorMethod(named)) {
            KavaReflector.accessible(named);
            return named;
        }
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            for (Method method : KavaReflector.declaredMethods(current)) {
                if (!DexFinderPredicates.isFavoriteItemConvertFromCursorMethod(method)) continue;
                KavaReflector.accessible(method);
                return method;
            }
            current = current.getSuperclass();
        }
        return null;
    }

    static boolean isVideoPathOwnerGetter(Method method, Class<?> owner) {
        return method != null
                && owner != null
                && KavaReflector.isStatic(method)
                && method.getParameterTypes().length == 0
                && owner.isAssignableFrom(method.getReturnType());
    }

    static boolean isVideoInfoByFileNameMethod(Method method, Class<?> expectedReturnType) {
        return method != null
                && expectedReturnType != null
                && KavaReflector.isStatic(method)
                && method.getParameterTypes().length == 1
                && method.getParameterTypes()[0] == String.class
                && method.getReturnType() == expectedReturnType;
    }

    static boolean samePackage(Class<?> left, Class<?> right) {
        if (left == null || right == null) return false;
        String leftName = left.getName();
        String rightName = right.getName();
        int leftDot = leftName.lastIndexOf('.');
        int rightDot = rightName.lastIndexOf('.');
        return leftDot == rightDot
                && leftDot >= 0
                && leftName.regionMatches(0, rightName, 0, leftDot);
    }

    static boolean isVoicePlaybackStartMethod(Method method) {
        return method != null
                && isExactInstanceMethod(
                        method,
                        method.getDeclaringClass(),
                        boolean.class,
                        String.class, boolean.class, boolean.class, int.class)
                && DexFinderCtors.findByExactTypes(method.getDeclaringClass(), Context.class, int.class) != null;
    }

    static boolean isExactInstanceMethod(Method method,
                                          Class<?> owner,
                                          Class<?> returnType,
                                          Class<?>... parameterTypes) {
        return method != null
                && owner != null
                && method.getDeclaringClass() == owner
                && !KavaReflector.isStatic(method)
                && method.getReturnType() == returnType
                && Arrays.equals(method.getParameterTypes(), parameterTypes);
    }

    static boolean isVoiceInfoStorageQueryMethod(Method method) {
        if (method == null || KavaReflector.isStatic(method)) return false;
        Class<?>[] params = method.getParameterTypes();
        Class<?> returnType = method.getReturnType();
        return params.length == 1
                && params[0] == String.class
                && returnType != void.class
                && !returnType.isPrimitive();
    }

    static boolean isVoiceInfoQueryMethod(Method method, Class<?> voiceInfoClass) {
        if (method == null || voiceInfoClass == null || !KavaReflector.isStatic(method)) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 1
                && params[0] == String.class
                && method.getReturnType() == voiceInfoClass;
    }

    static boolean isContactMuteStateMethod(Method method, Method muteMethod) {
        if (method == null || !DexFinderPredicates.isContactMuteMethod(muteMethod)
                || !KavaReflector.isStatic(method)
                || method.getReturnType() != boolean.class
                || method.getDeclaringClass() != muteMethod.getDeclaringClass()) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 1 && params[0] == muteMethod.getParameterTypes()[0];
    }

    static boolean isContactStorageQueryMethod(Method method, Class<?> contactType) {
        if (method == null || contactType == null || KavaReflector.isStatic(method)
                || method.getReturnType() != contactType) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 2
                && params[0] == String.class
                && params[1] == boolean.class;
    }

    static boolean isContactStorageGetterMethod(Method method, Method query) {
        if (method == null || query == null || KavaReflector.isStatic(method)
                || method.getParameterTypes().length != 0) return false;
        Class<?> returnType = method.getReturnType();
        return returnType != void.class
                && !returnType.isPrimitive()
                && query.getDeclaringClass().isAssignableFrom(returnType);
    }

    static boolean isChatroomMuteBuildMethod(Method method) {
        if (method == null || KavaReflector.isStatic(method)
                || method.getReturnType() == void.class
                || method.getReturnType().isPrimitive()
                || !method.getReturnType().getName().startsWith("com.tencent.mm.roomsdk.model.factory.")) {
            return false;
        }
        Class<?>[] params = method.getParameterTypes();
        return (params.length == 2 || params.length == 3)
                && params[0] == String.class
                && params[1] == int.class
                && (params.length == 2 || params[2] == int.class);
    }

    static boolean isChatroomMuteServiceGetterMethod(Method method, Method build) {
        if (method == null || build == null || KavaReflector.isStatic(method)) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 1
                && params[0] == String.class
                && method.getReturnType() == build.getDeclaringClass();
    }

    static boolean isChatroomMuteSubmitMethod(Method method, Method build) {
        return method != null
                && build != null
                && !KavaReflector.isStatic(method)
                && method.getReturnType() == void.class
                && method.getParameterTypes().length == 0
                && method.getDeclaringClass().isAssignableFrom(build.getReturnType());
    }

    static boolean isLocalSystemMessageMethod(Method method) {
        if (method == null || method.getReturnType() != void.class) return false;
        if (KavaReflector.isStatic(method)) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 3
                && params[0] == String.class
                && params[1] == String.class
                && params[2] == String.class;
    }

    static boolean isNoArgStringMethod(Method method) {
        return method != null
                && method.getReturnType() == String.class
                && method.getParameterTypes().length == 0;
    }

    static boolean isStringBooleanMethod(Method method) {
        if (method == null || method.getReturnType() != boolean.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 1 && params[0] == String.class;
    }

    static boolean isPatCreatePairMethod(Method method) {
        if (method == null || KavaReflector.isStatic(method)) return false;
        if (method.getReturnType() != Pair.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 6
                && params[0] == String.class
                && params[1] == String.class
                && params[2] == String.class
                && params[3] == String.class
                && (params[4] == int.class || params[4] == Integer.class)
                && (params[5] == long.class || params[5] == Long.class);
    }

    static boolean isPatSuffixMethod(Method method) {
        if (method == null || KavaReflector.isStatic(method)) return false;
        if (method.getReturnType() != String.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 2
                && params[0] == String.class
                && params[1] == String.class;
    }

    static boolean isPatCanSendMethod(Method method) {
        if (method == null || KavaReflector.isStatic(method)) return false;
        if (method.getReturnType() != boolean.class && method.getReturnType() != Boolean.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 3
                && (params[0] == int.class || params[0] == Integer.class)
                && params[1] == String.class
                && params[2] == String.class;
    }

    static boolean isEmojiSendMethod(Method method) {
        if (method == null || method.getReturnType() != void.class) return false;
        Class<?>[] params = method.getParameterTypes();
        if (params.length < 4) return false;
        return params[0] == String.class
                && DexFinderPredicates.isEmojiInfoClass(params[1]);
    }

    static boolean isEmojiCreateInfoMethod(Method method) {
        if (method == null || !DexFinderPredicates.isEmojiInfoClass(method.getReturnType())) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 4
                && params[0] == String.class
                && (params[1] == int.class || params[1] == Integer.class)
                && (params[2] == int.class || params[2] == Integer.class)
                && (params[3] == int.class || params[3] == Integer.class);
    }

    static boolean isEmojiUpdateInfoMethod(Method method) {
        if (method == null || method.getReturnType() != void.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 1 && DexFinderPredicates.isEmojiInfoClass(params[0]);
    }

    static boolean isSnsShareAppMsgMethod(Method method) {
        if (method == null || KavaReflector.isStatic(method)) return false;
        if (method.getReturnType() == void.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 4
                && "com.tencent.mm.opensdk.modelmsg.WXMediaMessage".equals(params[0].getName())
                && params[1] == String.class
                && params[2] == String.class
                && params[3] == String.class;
    }

    static boolean isPatDisplayTemplateMethod(Method method) {
        if (method == null || method.getReturnType() == void.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 2
                && !params[0].isPrimitive()
                && params[1] == String.class;
    }

    static boolean isLocalMessageInsertMethod(Method method) {
        if (method == null || method.getReturnType() != long.class) return false;
        if (!KavaReflector.isStatic(method)) return false;
        Class<?>[] params = method.getParameterTypes();
        if (params.length != 1) return false;
        Class<?> msgClass = params[0];
        if (msgClass == null || !msgClass.getName().startsWith("com.tencent.mm.storage.")) return false;
        return KavaReflector.findConstructor(msgClass) != null
                || KavaReflector.findConstructor(msgClass, String.class) != null;
    }

    static boolean isLocalMessageCreateTimeMethod(Method method) {
        if (method == null || method.getReturnType() != long.class) return false;
        if (!KavaReflector.isStatic(method)) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 2
                && params[0] == String.class
                && (params[1] == long.class || params[1] == Long.class);
    }

    static boolean isChatPageStartMethod(Method method) {
        if (method == null || method.getReturnType() != void.class) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 3
                && params[0] == String.class
                && params[1] == Bundle.class
                && (params[2] == boolean.class || params[2] == Boolean.class);
    }

    static boolean isSendImageAppInfoMethod(Method method, Class<?> sendImageAsyncParamsClass) {
        if (!DexFinderPredicates.isSendImageMethod(method)) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 8
                && params[5] == String.class
                && params[6] == String.class;
    }

    static boolean isSendImageAsyncSubmitMethod(Method method, Class<?> sendImageAsyncParamsClass) {
        if (method == null || KavaReflector.isStatic(method)) return false;
        if (KavaReflector.isAbstract(method.getModifiers())) return false;
        Class<?>[] params = method.getParameterTypes();
        return params.length == 1
                && sendImageAsyncParamsClass != null
                && params[0] == sendImageAsyncParamsClass;
    }

    static boolean isImageCdnSubmitMethod(Method method, Class<?> imageCdnTaskClass) {
        if (method == null || imageCdnTaskClass == null) return false;
        Class<?>[] params = method.getParameterTypes();
        if (params.length != 1 && params.length != 2) return false;
        if (!params[0].isAssignableFrom(imageCdnTaskClass)
                && !imageCdnTaskClass.isAssignableFrom(params[0])) {
            return false;
        }
        if (params.length == 2 && params[1] != int.class && params[1] != Integer.class) return false;
        Class<?> ret = method.getReturnType();
        return ret == boolean.class || ret == Boolean.class || ret == int.class || ret == Integer.class
                || ret == imageCdnTaskClass || ret == void.class;
    }

    static boolean isImageCdnServiceGetterMethod(Method method, Method imageCdnSubmitMethod) {
        return method != null
                && imageCdnSubmitMethod != null
                && KavaReflector.isStatic(method)
                && method.getParameterTypes().length == 0
                && method.getReturnType() == imageCdnSubmitMethod.getDeclaringClass();
    }

    static boolean isProtobufStaticDispatch(Method method, Class<?> reqResp, Class<?> callback, Class<?> protobufNetSceneBaseClass) {
        if (method == null || reqResp == null || callback == null) return false;
        Class<?>[] params = method.getParameterTypes();
        return KavaReflector.isStatic(method)
                && params != null
                && params.length == 3
                && params[0] == reqResp
                && params[1] == callback
                && params[2] == boolean.class
                && protobufNetSceneBaseClass != null
                && method.getReturnType() == protobufNetSceneBaseClass;
    }

    static boolean isPreferredImageCdnSubmitMethod(Method method, Class<?> imageCdnTaskClass) {
        if (!DexFinderPredicates.isImageCdnSubmitMethod(method, imageCdnTaskClass) || KavaReflector.isStatic(method)) return false;
        Class<?>[] params = method.getParameterTypes();
        if (params.length != 2 || (params[1] != int.class && params[1] != Integer.class)) return false;
        Class<?> ret = method.getReturnType();
        return ret == boolean.class || ret == Boolean.class;
    }

    static boolean isProtobufCallbackMethod(Method method, Class<?> protobufNetSceneBaseClass) {
        if (method == null) return false;
        if (!"callback".equals(method.getName()) || method.getReturnType() != int.class) return false;
        Class<?> owner = method.getDeclaringClass();
        Class<?>[] params = method.getParameterTypes();
        return owner != null
                && owner.isInterface()
                && params.length == 5
                && params[0] == int.class
                && params[1] == int.class
                && params[2] == String.class
                && params[3] != null
                && params[3] != Object.class
                && protobufNetSceneBaseClass != null
                && params[4] == protobufNetSceneBaseClass;
    }

    static boolean isOnGYNetEndMethod(Method method) {
        if (method == null || !"onGYNetEnd".equals(method.getName())) return false;
        Class<?> owner = method.getDeclaringClass();
        Class<?>[] params = method.getParameterTypes();
        return owner != null
                && owner.isInterface()
                && params != null
                && params.length == 6
                && params[0] == int.class
                && params[1] == int.class
                && params[2] == int.class
                && params[3] == String.class;
    }

    static boolean isProtobufSceneEndMethod(Method method, Class<?> protobufNetSceneBaseClass) {
        if (method == null || !"onSceneEnd".equals(method.getName())) return false;
        Class<?> owner = method.getDeclaringClass();
        Class<?>[] params = method.getParameterTypes();
        return owner != null
                && !owner.isInterface()
                && method.getReturnType() == void.class
                && params != null
                && params.length == 4
                && params[0] == int.class
                && params[1] == int.class
                && params[2] == String.class
                && protobufNetSceneBaseClass != null
                && protobufNetSceneBaseClass.isAssignableFrom(params[3]);
    }

    static boolean isNoArgVoidMethod(Method method) {
        return method != null
                && method.getReturnType() == void.class
                && method.getParameterTypes().length == 0;
    }

    static boolean isChatFooterSendClickMethod(Method method) {
        if (method == null) return false;
        if (!"onClick".equals(method.getName())) return false;
        if (method.getReturnType() != void.class) return false;
        Class<?>[] params = method.getParameterTypes();
        if (params.length != 1 || params[0] != android.view.View.class) return false;
        Class<?> owner = method.getDeclaringClass();
        if (owner == null) return false;
        if (!"com.tencent.mm.pluginsdk.ui.chat".equals(owner.getPackage() != null ? owner.getPackage().getName() : "")) {
            return false;
        }
        for (java.lang.reflect.Field field : KavaReflector.declaredFields(owner)) {
            Class<?> type = field.getType();
            if (type != null && "com.tencent.mm.pluginsdk.ui.chat.ChatFooter".equals(type.getName())) {
                return true;
            }
        }
        // 8.0.80 起该监听把 ChatFooter 存成其它类型（实测字段类型 eb6/a），
        // 但构造参数仍是 ChatFooter，用构造签名兜底。
        for (java.lang.reflect.Constructor<?> ctor : KavaReflector.declaredConstructors(owner)) {
            for (Class<?> param : ctor.getParameterTypes()) {
                if (param != null
                        && "com.tencent.mm.pluginsdk.ui.chat.ChatFooter".equals(param.getName())) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean isGetContactAddMethod(Method method) {
        if (method == null || method.getReturnType() != void.class) return false;
        Class<?>[] params = method.getParameterTypes();
        if (params == null) return false;
        if (params.length == 2) {
            return params[0] == String.class && params[1] == String.class;
        }
        return params.length == 3
                && params[0] == String.class
                && params[1] == String.class
                && (params[2] == int.class || params[2] == Integer.class);
    }

    static boolean isGetContactServiceGetter(Method method, Class<?> serviceType) {
        if (method == null || serviceType == null) return false;
        return KavaReflector.isStatic(method)
                && method.getParameterTypes().length == 0
                && serviceType.isAssignableFrom(method.getReturnType());
    }
}
