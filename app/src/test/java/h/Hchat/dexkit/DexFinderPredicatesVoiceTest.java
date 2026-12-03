package h.Hchat.dexkit;

import com.tencent.mm.storage.VoiceParam;
import org.junit.Test;
import java.lang.reflect.Method;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 语音 DexFinder 校验器回归：静态/返回类型/参数个数与参数类型。 */
public class DexFinderPredicatesVoiceTest {
    public static class VoiceMethods {
        public static boolean finish3(String a, int b, int c) { return true; }
        public static boolean finish4(String a, int b, int c, VoiceParam d) { return true; }
        public static boolean finish5(String a, int b, int c, VoiceParam d, String e) { return true; }
        public static boolean finish5Bad(String a, int b, int c, VoiceParam d, Object e) { return true; }
        public static int finishReturnInt(String a, int b, int c) { return 0; }
        public boolean finishInstance(String a, int b, int c) { return true; }
        public static boolean finish2(String a, int b) { return true; }
        public static boolean finishBoxed(String a, Integer b, Integer c) { return true; }
        public static boolean finishBadSecond(String a, long b, int c) { return true; }
        public static boolean finish4WrongOwner(String a, int b, int c, String d) { return true; }

        public String path3(VoiceParam a, String b, boolean c) { return ""; }
        public static String pathStatic(VoiceParam a, String b, boolean c) { return ""; }
        public int pathWrongReturn(VoiceParam a, String b, boolean c) { return 0; }
        public String pathWrongFirst(String a, String b, boolean c) { return ""; }
        public String pathWrongSecond(VoiceParam a, int b, boolean c) { return ""; }
        public String pathWrongCount(VoiceParam a, String b) { return ""; }
    }

    public abstract static class AbstractPath {
        public abstract String path(VoiceParam a, String b, boolean c);
    }

    private static Method method(String name, Class<?>... params) throws Exception {
        return VoiceMethods.class.getMethod(name, params);
    }

    @Test
    public void finishRecordAcceptsThreeFourAndFiveParamStatics() throws Exception {
        assertTrue(DexFinderPredicates.isVoiceFinishRecordMethod(method("finish3", String.class, int.class, int.class)));
        assertTrue(DexFinderPredicates.isVoiceFinishRecordMethod(method("finish4", String.class, int.class, int.class, VoiceParam.class)));
        assertTrue(DexFinderPredicates.isVoiceFinishRecordMethod(method("finish5", String.class, int.class, int.class, VoiceParam.class, String.class)));
        assertTrue(DexFinderPredicates.isVoiceFinishRecordMethod(method("finishBoxed", String.class, Integer.class, Integer.class)));
    }

    @Test
    public void finishRecordRejectsWrongShapes() throws Exception {
        assertFalse(DexFinderPredicates.isVoiceFinishRecordMethod(null));
        assertFalse(DexFinderPredicates.isVoiceFinishRecordMethod(method("finishReturnInt", String.class, int.class, int.class)));
        assertFalse(DexFinderPredicates.isVoiceFinishRecordMethod(method("finishInstance", String.class, int.class, int.class)));
        assertFalse(DexFinderPredicates.isVoiceFinishRecordMethod(method("finish2", String.class, int.class)));
        assertFalse(DexFinderPredicates.isVoiceFinishRecordMethod(method("finish5Bad", String.class, int.class, int.class, VoiceParam.class, Object.class)));
        assertFalse(DexFinderPredicates.isVoiceFinishRecordMethod(method("finishBadSecond", String.class, long.class, int.class)));
        assertFalse(DexFinderPredicates.isVoiceFinishRecordMethod(method("finish4WrongOwner", String.class, int.class, int.class, String.class)));
    }

    @Test
    public void messagePathAcceptsInstanceThreeParam() throws Exception {
        assertTrue(DexFinderPredicates.isVoiceMessagePathMethod(method("path3", VoiceParam.class, String.class, boolean.class)));
    }

    @Test
    public void messagePathRejectsStaticAbstractAndWrongShapes() throws Exception {
        assertFalse(DexFinderPredicates.isVoiceMessagePathMethod(null));
        assertFalse(DexFinderPredicates.isVoiceMessagePathMethod(method("pathStatic", VoiceParam.class, String.class, boolean.class)));
        assertFalse(DexFinderPredicates.isVoiceMessagePathMethod(method("pathWrongReturn", VoiceParam.class, String.class, boolean.class)));
        assertFalse(DexFinderPredicates.isVoiceMessagePathMethod(method("pathWrongFirst", String.class, String.class, boolean.class)));
        assertFalse(DexFinderPredicates.isVoiceMessagePathMethod(method("pathWrongSecond", VoiceParam.class, int.class, boolean.class)));
        assertFalse(DexFinderPredicates.isVoiceMessagePathMethod(method("pathWrongCount", VoiceParam.class, String.class)));
        Method abstractPath = AbstractPath.class.getMethod("path", VoiceParam.class, String.class, boolean.class);
        assertFalse(DexFinderPredicates.isVoiceMessagePathMethod(abstractPath));
    }
}
