package h.Hchat.dexkit;

import java.util.Collection;

/**
 * 朋友圈视频 helper 定位的唯一性判定。
 *
 * <p>DexKit 结果必须同时满足"锚点全部命中"和"候选唯一"，否则宁可放弃定位，
 * 也不要从多个形状相近的方法里猜一个。这里把判定从 {@link DexFinder} 拆出来，
 * 便于 Gradle 单测覆盖，也避免这段规则散落在 Hook 代码里。
 */
public final class SnsVideoLocatorSupport {
    private SnsVideoLocatorSupport() {}

    /** anchorsComplete 为 false 或候选数不为 1 时返回 null（拒绝定位）。 */
    public static <T> T selectSingleCandidate(boolean anchorsComplete, Collection<T> candidates) {
        if (!anchorsComplete || candidates == null || candidates.size() != 1) return null;
        return candidates.iterator().next();
    }

    /** 诊断用：说明为什么拒绝候选（成功时返回 null）。 */
    public static String rejectionReason(boolean anchorsComplete, int candidateCount) {
        if (selectSingleCandidate(anchorsComplete, candidateCount == 1
                ? java.util.Collections.singletonList(new Object()) : java.util.Collections.emptyList()) != null) {
            return null;
        }
        return "anchorsComplete=" + anchorsComplete + " uniqueAnchoredCandidates=" + candidateCount;
    }
}
