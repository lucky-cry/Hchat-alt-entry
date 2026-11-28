package h.Hchat.utils;

/**
 * 模块日志入口。
 *
 * 迁移 libxposed 102 时，运行时不再有 XposedBridge，因此日志改为：
 * - 由入口注册 Sink（102 走 module.log，legacy 走 XposedBridge）；
 * - 未注册时回落 legacy 实现。
 */
public final class HLog {
    public static final String PREFS_NAME = "Hchat_log";
    public static final String KEY_ENABLED = "module_log_enabled";
    private static final int MAX_BUFFERED_LOGS = 4000;
    private static final int MAX_ENTRY_CHARS = 12000;

    public interface Sink {
        void log(String message, Throwable throwable);
    }

    private static volatile Sink sink;
    private static volatile Boolean enabledOverride;
    private static final java.util.ArrayDeque<String> BUFFER = new java.util.ArrayDeque<>();
    private static final java.text.SimpleDateFormat TIME_FORMAT =
            new java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.US);

    private HLog() {
    }

    public static void installSink(Sink newSink) {
        sink = newSink;
    }

    /** 测试版默认输出，正式版默认关闭；设置页可覆盖。 */
    public static boolean defaultEnabled() {
        try {
            String version = h.Hchat.BuildConfig.VERSION_NAME;
            return h.Hchat.BuildConfig.DEBUG
                    || (version != null && version.contains("test"));
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isEnabled() {
        Boolean override = enabledOverride;
        return override != null ? override : defaultEnabled();
    }

    public static void setEnabled(boolean enabled) {
        enabledOverride = enabled;
    }

    public static void clearOverride() {
        enabledOverride = null;
    }

    public static void e(String message) {
        e(message, null);
    }

    public static void d(String message) {
        e(message, null);
    }

    public static void d(String message, Throwable throwable) {
        e(message, throwable);
    }

    public static void w(String message) {
        e(message, null);
    }

    public static void w(String message, Throwable throwable) {
        e(message, throwable);
    }

    public static void i(String message) {
        e(message, null);
    }

    public static void e(String message, Throwable throwable) {
        if (!isEnabled()) return;
        record(message, throwable);
        Sink current = sink;
        if (current != null) {
            try {
                current.log(message, throwable);
                return;
            } catch (Throwable ignored) {
                // 落到 legacy，避免日志本身把功能打断
            }
        }
        LogcatSink.log(message, throwable);
    }

    private static void record(String message, Throwable throwable) {
        StringBuilder entry = new StringBuilder(160);
        synchronized (BUFFER) {
            entry.append('[').append(TIME_FORMAT.format(new java.util.Date())).append("] [")
                    .append(Thread.currentThread().getName()).append("] ");
            if (message != null) entry.append(message);
            if (throwable != null) {
                java.io.StringWriter writer = new java.io.StringWriter();
                throwable.printStackTrace(new java.io.PrintWriter(writer));
                entry.append('\n').append(writer);
            }
            String text = entry.toString();
            if (text.length() > MAX_ENTRY_CHARS) {
                text = text.substring(0, MAX_ENTRY_CHARS) + "\n...日志已截断";
            }
            BUFFER.addLast(text);
            while (BUFFER.size() > MAX_BUFFERED_LOGS) BUFFER.removeFirst();
        }
    }

    /** 只导出 Hchat 自身日志，不包含微信/LSPosed 其他模块日志。 */
    public static String snapshotLogs() {
        synchronized (BUFFER) {
            StringBuilder out = new StringBuilder();
            for (String line : BUFFER) {
                out.append(line).append('\n');
            }
            return out.toString();
        }
    }

    public static int bufferedCount() {
        synchronized (BUFFER) {
            return BUFFER.size();
        }
    }

    public static void clearLogs() {
        synchronized (BUFFER) {
            BUFFER.clear();
        }
    }

    /** 兜底输出：Sink 未注入时写 logcat（102 环境不存在 legacy XposedBridge）。 */
    private static final class LogcatSink {
        static void log(String message, Throwable throwable) {
            android.util.Log.e("Hchat", message, throwable);
        }
    }
}
