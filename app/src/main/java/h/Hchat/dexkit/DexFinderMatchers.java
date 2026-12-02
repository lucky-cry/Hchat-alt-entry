package h.Hchat.dexkit;

import java.util.Arrays;

import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

/** DexFinder 的 DexKit 查询构造器。 */
final class DexFinderMatchers {
    private DexFinderMatchers() {
    }

    static FindMethod methodUsingStrings(String... strings) {
        FindMethod fm = new FindMethod();
        MethodMatcher mm = new MethodMatcher();
        mm.usingStrings(Arrays.asList(strings));
        fm.matcher(mm);
        return fm;
    }

    static FindMethod methodUsingStringsAndName(String methodName, String... strings) {
        FindMethod fm = new FindMethod();
        MethodMatcher mm = new MethodMatcher();
        mm.name(methodName);
        mm.usingStrings(Arrays.asList(strings));
        fm.matcher(mm);
        return fm;
    }

    static FindClass classUsingStrings(String... strings) {
        FindClass fc = new FindClass();
        ClassMatcher cm = new ClassMatcher();
        cm.usingStrings(Arrays.asList(strings));
        fc.matcher(cm);
        return fc;
    }

    static FindClass classByName(String name) {
        FindClass fc = new FindClass();
        ClassMatcher cm = new ClassMatcher();
        cm.className(name);
        fc.matcher(cm);
        return fc;
    }
}
