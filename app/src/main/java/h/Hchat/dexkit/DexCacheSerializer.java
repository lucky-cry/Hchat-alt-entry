package h.Hchat.dexkit;

import android.content.SharedPreferences;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import h.Hchat.utils.KavaReflector;

/** DexFinder 缓存里类/方法描述符的序列化与反序列化。 */
final class DexCacheSerializer {
    private final SharedPreferences prefs;
    private final ClassLoader classLoader;
    private final Runnable onInvalid;

    DexCacheSerializer(SharedPreferences prefs, ClassLoader classLoader, Runnable onInvalid) {
        this.prefs = prefs;
        this.classLoader = classLoader;
        this.onInvalid = onInvalid;
    }

    Class<?> loadClass(String key) {
        try {
            String name = prefs.getString(key, "");
            if (name == null || name.length() == 0) return null;
            Class<?> value = KavaReflector.loadClass(name, classLoader);
            if (value == null) invalidate();
            return value;
        } catch (Throwable e) {
            invalidate();
            h.Hchat.utils.HLog.wRateLimited(
                    "dex.loadClass", "[Hchat:DexFinder]" + " 反射加载缓存类失败: " + key + " " + e.getMessage(), e);
            return null;
        }
    }

    List<Class<?>> loadClassList(String key) {
        List<Class<?>> result = new ArrayList<>();
        try {
            String text = prefs.getString(key, "");
            if (text == null || text.length() == 0) return result;
            String[] names = text.split(",");
            for (String raw : names) {
                String name = raw.trim();
                if (name.length() == 0) continue;
                try {
                    Class<?> clazz = KavaReflector.loadClass(name, classLoader);
                    if (clazz == null) invalidate();
                    if (!result.contains(clazz)) result.add(clazz);
                } catch (Throwable ignored) {
                    invalidate();
                }
            }
        } catch (Throwable ignored) {
            invalidate();
        }
        return result;
    }

    Method loadMethod(String key) {
        try {
            String spec = prefs.getString(key, "");
            if (spec == null || spec.length() == 0) return null;
            Method value = loadMethodSpec(spec);
            if (value == null) invalidate();
            return value;
        } catch (Throwable ignored) {
            invalidate();
            return null;
        }
    }

    List<Method> loadMethodList(String key) {
        List<Method> result = new ArrayList<>();
        try {
            String text = prefs.getString(key, "");
            if (text == null || text.length() == 0) return result;
            String[] specs = text.split("\\n");
            for (String spec : specs) {
                Method method = loadMethodSpec(spec.trim());
                if (method != null && !result.contains(method)) result.add(method);
            }
        } catch (Throwable ignored) {
        }
        return result;
    }

    Method loadMethodSpec(String spec) {
        try {
            if (spec == null || spec.length() == 0) return null;
            int hash = spec.indexOf('#');
            int left = spec.indexOf('(', hash + 1);
            int right = spec.indexOf(')', left + 1);
            if (hash <= 0 || left <= hash || right < left) {
                invalidate();
                return null;
            }
            Class<?> owner = KavaReflector.loadClass(spec.substring(0, hash), classLoader);
            String name = spec.substring(hash + 1, left);
            String paramsText = spec.substring(left + 1, right);
            Class<?>[] params = parseParamTypes(paramsText);
            return KavaReflector.findDeclaredMethod(owner, name, params);
        } catch (Throwable ignored) {
            return null;
        }
    }

    Class<?>[] parseParamTypes(String paramsText) throws ClassNotFoundException {
        if (paramsText == null || paramsText.length() == 0) return new Class<?>[0];
        String[] names = paramsText.split(",");
        Class<?>[] result = new Class<?>[names.length];
        for (int i = 0; i < names.length; i++) {
            result[i] = typeOf(names[i].trim());
        }
        return result;
    }

    void putClass(SharedPreferences.Editor editor, String key, Class<?> clazz) {
        editor.putString(key, clazz != null ? clazz.getName() : "");
    }

    void putMethod(SharedPreferences.Editor editor, String key, Method method) {
        editor.putString(key, method != null ? methodSpec(method) : "");
    }

    void putMethodList(SharedPreferences.Editor editor, String key, List<Method> methods) {
        StringBuilder sb = new StringBuilder();
        if (methods != null) {
            for (Method method : methods) {
                if (method == null) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(methodSpec(method));
            }
        }
        editor.putString(key, sb.toString());
    }

    String joinClassNames(List<Class<?>> classes) {
        if (classes == null || classes.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Class<?> clazz : classes) {
            if (clazz == null) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(clazz.getName());
        }
        return sb.toString();
    }

    String methodSpec(Method method) {
        StringBuilder sb = new StringBuilder();
        sb.append(method.getDeclaringClass().getName())
                .append('#')
                .append(method.getName())
                .append('(');
        Class<?>[] params = method.getParameterTypes();
        for (int i = 0; i < params.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(params[i].getName());
        }
        return sb.append(')').toString();
    }

    private Class<?> typeOf(String name) throws ClassNotFoundException {
        if ("boolean".equals(name)) return boolean.class;
        if ("byte".equals(name)) return byte.class;
        if ("char".equals(name)) return char.class;
        if ("short".equals(name)) return short.class;
        if ("int".equals(name)) return int.class;
        if ("long".equals(name)) return long.class;
        if ("float".equals(name)) return float.class;
        if ("double".equals(name)) return double.class;
        if ("void".equals(name)) return void.class;
        return KavaReflector.loadClass(name, classLoader);
    }

    private void invalidate() {
        if (onInvalid != null) onInvalid.run();
    }
}
