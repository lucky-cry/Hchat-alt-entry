package h.Hchat.dexkit;

import android.content.Context;
import android.content.SharedPreferences;

import h.Hchat.preferences.HchatStorage;

/** DexFinder 解析缓存 SharedPreferences 入口。 */
final class DexCachePreferences {
    private static final String PREFS_NAME = "Hchat_dex_cache";

    private DexCachePreferences() {
    }

    static SharedPreferences open(Context hostContext) {
        return HchatStorage.preferences(hostContext, PREFS_NAME);
    }
}
