package h.Hchat.utils;

import java.io.File;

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
    private static final long MAX_LOG_FILE_BYTES = 4L * 1024L * 1024L;

    private static File logDirectory;
    private static File currentLogFile;
    private static File previousLogFile;
    private static java.io.BufferedWriter logWriter;
    private static final java.util.ArrayDeque<String> PENDING_FILE =
            new java.util.ArrayDeque<>();

    private HLog() {
    }

    public static void installSink(Sink newSink) {
        sink = newSink;
    }

    /** 设置落盘目录；首次调用时把上一次进程的 current.log 轮转为 previous.log。 */
    public static synchronized void setLogDirectory(File directory) {
        if (directory == null) return;
        if (logDirectory != null && logDirectory.equals(directory)) return;
        closeLogWriter();
        logDirectory = directory;
        try {
            directory.mkdirs();
            currentLogFile = new File(directory, "current.log");
            previousLogFile = new File(directory, "previous.log");
            if (currentLogFile.exists()) {
                previousLogFile.delete();
                currentLogFile.renameTo(previousLogFile);
            }
            openLogWriter();
            flushPendingFileLocked();
        } catch (Throwable ignored) {
            currentLogFile = null;
            previousLogFile = null;
            logWriter = null;
        }
    }

    private static void flushPendingFileLocked() {
        if (logWriter == null || PENDING_FILE.isEmpty()) return;
        try {
            while (!PENDING_FILE.isEmpty()) {
                logWriter.write(PENDING_FILE.removeFirst());
                logWriter.newLine();
            }
            logWriter.flush();
        } catch (Throwable ignored) {
        }
    }

    public static synchronized String readPreviousProcessLogs() {
        if (previousLogFile == null || !previousLogFile.isFile()) return "";
        return readTextLimited(previousLogFile, 512 * 1024);
    }

    private static String readTextLimited(File file, int limit) {
        try (java.io.FileInputStream input = new java.io.FileInputStream(file)) {
            byte[] data = new byte[Math.min(limit, (int) Math.max(0, file.length()))];
            int offset = 0;
            while (offset < data.length) {
                int read = input.read(data, offset, data.length - offset);
                if (read <= 0) break;
                offset += read;
            }
            return new String(data, 0, offset, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static void openLogWriter() {
        if (currentLogFile == null) return;
        try {
            logWriter = new java.io.BufferedWriter(new java.io.OutputStreamWriter(
                    new java.io.FileOutputStream(currentLogFile, true),
                    java.nio.charset.StandardCharsets.UTF_8));
        } catch (Throwable ignored) {
            logWriter = null;
        }
    }

    private static void closeLogWriter() {
        if (logWriter == null) return;
        try {
            logWriter.flush();
            logWriter.close();
        } catch (Throwable ignored) {
        }
        logWriter = null;
    }

    private static void rotateLogFileLocked() {
        closeLogWriter();
        try {
            if (previousLogFile != null) previousLogFile.delete();
            if (currentLogFile != null) currentLogFile.renameTo(previousLogFile);
            openLogWriter();
        } catch (Throwable ignored) {
            logWriter = null;
        }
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
        log("D", message, null);
    }

    public static void d(String message, Throwable throwable) {
        log("D", message, throwable);
    }

    public static void w(String message) {
        log("W", message, null);
    }

    public static void w(String message, Throwable throwable) {
        log("W", message, throwable);
    }

    public static void i(String message) {
        log("I", message, null);
    }

    public static void e(String message, Throwable throwable) {
        log("E", message, throwable);
    }

    private static void log(String level, String message, Throwable throwable) {
        if (!isEnabled()) return;
        record(level, message, throwable);
        Sink current = sink;
        if (current != null) {
            try {
                current.log(level + " " + (message == null ? "" : message), throwable);
                return;
            } catch (Throwable ignored) {
                // 落到 logcat，避免日志本身把功能打断
            }
        }
        LogcatSink.log(level + " " + (message == null ? "" : message), throwable);
    }

    private static void record(String level, String message, Throwable throwable) {
        StringBuilder entry = new StringBuilder(160);
        entry.append('[').append(TIME_FORMAT.format(new java.util.Date())).append("] [")
                .append(android.os.Process.myPid()).append("] [")
                .append(Thread.currentThread().getName()).append("] [")
                .append(level).append("] ");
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
        synchronized (BUFFER) {
            BUFFER.addLast(text);
            while (BUFFER.size() > MAX_BUFFERED_LOGS) BUFFER.removeFirst();
        }
        appendToFile(text);
    }

    private static synchronized void appendToFile(String text) {
        if (logWriter == null) {
            PENDING_FILE.addLast(text);
            while (PENDING_FILE.size() > 500) PENDING_FILE.removeFirst();
            return;
        }
        try {
            logWriter.write(text);
            logWriter.newLine();
            logWriter.flush();
            if (currentLogFile != null && currentLogFile.length() > MAX_LOG_FILE_BYTES) {
                rotateLogFileLocked();
            }
        } catch (Throwable ignored) {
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

    public static synchronized void clearLogs() {
        synchronized (BUFFER) {
            BUFFER.clear();
        }
        closeLogWriter();
        try {
            if (currentLogFile != null) currentLogFile.delete();
            openLogWriter();
        } catch (Throwable ignored) {
        }
    }

    /** 兜底输出：Sink 未注入时写 logcat（102 环境不存在 legacy XposedBridge）。 */
    private static final class LogcatSink {
        static void log(String message, Throwable throwable) {
            android.util.Log.e("Hchat", message, throwable);
        }
    }
}
