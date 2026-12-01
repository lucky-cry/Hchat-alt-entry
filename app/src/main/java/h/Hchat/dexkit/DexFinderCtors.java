package h.Hchat.dexkit;

import java.lang.reflect.Constructor;

import h.Hchat.utils.KavaReflector;

/** DexFinder 里与 DexKit 无关的构造器/类型形状查找。 */
final class DexFinderCtors {
    private DexFinderCtors() {
    }

    static Constructor<?> findByArgCount(Class<?> cl, int argCount) {
        if (cl == null) return null;
        for (Constructor<?> c : KavaReflector.declaredConstructors(cl)) {
            if (c.getParameterTypes().length == argCount) {
                return c;
            }
        }
        return null;
    }

    static Constructor<?> findFirstByArgCounts(Class<?> cl, int... argCounts) {
        if (cl == null || argCounts == null) return null;
        for (int argCount : argCounts) {
            Constructor<?> ctor = findByArgCount(cl, argCount);
            if (ctor != null) return ctor;
        }
        return null;
    }

    static Constructor<?> findLocalMessageConstructor(Class<?> cl) {
        Constructor<?> emptyCtor = findByExactTypes(cl);
        if (emptyCtor != null) return emptyCtor;
        return findByExactTypes(cl, String.class);
    }

    static Constructor<?> findByExactTypes(Class<?> cl, Class<?>... types) {
        if (cl == null || types == null) return null;
        for (Constructor<?> c : KavaReflector.declaredConstructors(cl)) {
            Class<?>[] params = c.getParameterTypes();
            if (params.length != types.length) continue;
            boolean match = true;
            for (int i = 0; i < params.length; i++) {
                if (params[i] != types[i]) {
                    match = false;
                    break;
                }
            }
            if (match) return c;
        }
        return null;
    }

    static boolean hasSqliteMutationShape(Class<?> cl) {
        Class<?> cur = cl;
        while (cur != null && cur != Object.class) {
            for (java.lang.reflect.Method m : KavaReflector.declaredMethods(cur)) {
                Class<?>[] params = m.getParameterTypes();
                Class<?> ret = m.getReturnType();
                if (ret == long.class && params.length == 3
                        && params[0] == String.class && params[1] == String.class
                        && android.content.ContentValues.class.isAssignableFrom(params[2])) {
                    return true;
                }
                if (ret == int.class && params.length == 3
                        && params[0] == String.class && params[1] == String.class
                        && params[2] == String[].class) {
                    return true;
                }
            }
            cur = cur.getSuperclass();
        }
        return false;
    }
}
