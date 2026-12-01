package h.Hchat.dexkit;

import android.content.SharedPreferences;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** DexFinder 可选缓存分组版本与字段清理。 */
final class DexCacheGroups {
    /** key、版本、字段前缀。 */
    static final String[][] OPTIONAL_GROUPS = {
            {"cache.favorite.version", "1", "favorite"},
            {"cache.msgdesc.version", "1", "msgDesc"},
            {"cache.wish.version", "1", "wish"},
            {"cache.protobuf.version", "1", "protobuf"},
            {"cache.sendtext.version", "2", "sendText"},
            {"cache.voice.version", "1", "voice"},
            {"cache.image.version", "1", "image"},
            {"cache.sns.version", "1", "sns"},
            {"cache.contact.version", "1", "getContact"},
            {"cache.chatpage.version", "1", "chatPage"},
            {"cache.revoke.version", "1", "revoke"},
            {"cache.video.version", "1", "video"},
            {"cache.sendvideo.version", "1", "sendVideo"}
    };

    private DexCacheGroups() {
    }

    static void applyInvalidation(
            DexFinder target,
            SharedPreferences prefs,
            Set<String> staleGroups
    ) {
        for (String[] group : OPTIONAL_GROUPS) {
            String versionKey = group[0];
            String expectedVersion = group[1];
            String prefix = group[2];
            if (expectedVersion.equals(prefs.getString(versionKey, ""))) continue;
            for (Field field : DexFinder.class.getDeclaredFields()) {
                if (!field.getName().startsWith(prefix)) continue;
                Class<?> type = field.getType();
                try {
                    field.setAccessible(true);
                    if (type == Method.class || type == Constructor.class || type == Class.class) {
                        field.set(target, null);
                    } else if (List.class.isAssignableFrom(type)) {
                        field.set(target, new ArrayList<>());
                    } else if (type == boolean.class) {
                        field.setBoolean(target, false);
                    }
                } catch (Throwable e) {
                    h.Hchat.utils.HLog.wRateLimited(
                            "dex.clearGroup." + field.getName(),
                            "[Hchat:DexFinder] 清理缓存分组字段失败: " + field.getName()
                                    + " " + e.getMessage(), e);
                }
            }
            h.Hchat.utils.HLog.i("[Hchat:DexFinder] 可选缓存分组失效: " + prefix);
            staleGroups.add(prefix);
        }
    }

    static void writeVersions(SharedPreferences.Editor editor, Set<String> staleGroups) {
        for (String[] group : OPTIONAL_GROUPS) {
            editor.putString(group[0], staleGroups.contains(group[2]) ? "" : group[1]);
        }
    }
}
