package h.Hchat.dexkit;

import java.util.Arrays;
import java.util.List;

import h.Hchat.utils.KavaReflector;
import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.ClassData;
import org.luckypray.dexkit.result.MethodData;

/** DexFinder 按锚点字符串收集候选类。 */
final class DexFinderCandidates {
    private DexFinderCandidates() {
    }

    static void collectClassCandidates(
            DexKitBridge dexKit,
            ClassLoader classLoader,
            List<Class<?>> out,
            int maxCount,
            String[][] anchors
    ) {
        if (out == null || anchors == null) return;
        for (String[] anchor : anchors) {
            try {
                List<ClassData> classes = dexKit.findClass(classUsingStrings(anchor));
                int max = Math.min(classes.size(), maxCount);
                for (int i = 0; i < max; i++) {
                    try {
                        Class<?> cl = KavaReflector.loadClass(classes.get(i).getName(), classLoader);
                        if (!out.contains(cl)) out.add(cl);
                    } catch (Throwable ignored) {
                    }
                }
                if (!out.isEmpty()) return;
            } catch (Throwable ignored) {
            }
        }
    }

    static void collectSendTextClassCandidates(
            DexKitBridge dexKit,
            ClassLoader classLoader,
            List<Class<?>> out,
            int maxCount,
            String[][] anchors
    ) {
        if (out == null || anchors == null) return;
        for (String[] anchor : anchors) {
            try {
                List<ClassData> classes = dexKit.findClass(classUsingStrings(anchor));
                int max = Math.min(classes.size(), maxCount);
                for (int i = 0; i < max; i++) {
                    try {
                        Class<?> cl = KavaReflector.loadClass(classes.get(i).getName(), classLoader);
                        if (!out.contains(cl)) out.add(cl);
                    } catch (Throwable ignored) {
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    static void collectSendTextMethodOwnerCandidates(
            DexKitBridge dexKit,
            ClassLoader classLoader,
            List<Class<?>> out,
            int maxCount,
            String[][] anchors
    ) {
        if (out == null || anchors == null) return;
        for (String[] anchor : anchors) {
            try {
                List<MethodData> methods = dexKit.findMethod(methodUsingStrings(anchor));
                int max = Math.min(methods.size(), maxCount);
                for (int i = 0; i < max; i++) {
                    try {
                        Class<?> cl = KavaReflector.loadClass(methods.get(i).getClassName(), classLoader);
                        if (!out.contains(cl)) out.add(cl);
                    } catch (Throwable ignored) {
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    static Class<?> findByStrings(DexKitBridge dexKit, ClassLoader classLoader, String... strings) {
        try {
            List<ClassData> classes = dexKit.findClass(classUsingStrings(strings));
            for (ClassData cd : classes) {
                try {
                    return KavaReflector.loadClass(cd.getName(), classLoader);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static FindClass classUsingStrings(String... strings) {
        FindClass fc = new FindClass();
        ClassMatcher cm = new ClassMatcher();
        cm.usingStrings(Arrays.asList(strings));
        fc.matcher(cm);
        return fc;
    }

    private static FindMethod methodUsingStrings(String... strings) {
        FindMethod fm = new FindMethod();
        MethodMatcher mm = new MethodMatcher();
        mm.usingStrings(Arrays.asList(strings));
        fm.matcher(mm);
        return fm;
    }

    static void collectMethodOwnerClass(ClassLoader classLoader, List<MethodData> methods, List<Class<?>> out) {
        for (MethodData m : methods) {
            try {
                Class<?> cl = KavaReflector.loadClass(m.getClassName(), classLoader);
                if (!out.contains(cl)) out.add(cl);
            } catch (Throwable ignored) {
            }
        }
    }

    static void addKnownAddMsgClass(ClassLoader classLoader, List<Class<?>> addMsgClasses, String className) {
        Class<?> clazz = KavaReflector.loadClass(className, classLoader);
        if (clazz == null) return;
        if (!addMsgClasses.contains(clazz)) {
            addMsgClasses.add(clazz);
        }
    }
}
