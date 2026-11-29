package h.Hchat.dexkit;

/** DexFinder 缓存快照版本、manifest 与分组版本常量。 */
final class DexCacheSchema {
    static final String COMPLETE = "cache.complete";
    static final String KEY = "cache.key";
    static final String SNAPSHOT_VERSION_KEY = "cache.snapshot.version";
    static final String SNAPSHOT_VERSION = "7";
    static final String MANIFEST = "cache.manifest";
    static final String CRITICAL_SCHEMA = "1";
    static final String GROUP_VERSIONS =
            "core=1|message=1|send=1|network=1|payment=1|misc=1";

    private DexCacheSchema() {
    }

    static String manifest(String runtimeCacheKey) {
        return SNAPSHOT_VERSION + "|" + CRITICAL_SCHEMA + "|" + GROUP_VERSIONS + "|" + runtimeCacheKey;
    }
}
