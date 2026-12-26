package cn.lingxi.companion;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Privacy-safe runtime error & diagnostics file logger.
 * Writes rotated diagnostics to private app storage.
 */
final class DiagLogger {
    private static final long MAX_FILE_BYTES = 512L * 1024L;
    private static final int MAX_KEEP_FILES = 7;
    private static volatile DiagLogger instance;
    private static boolean crashHandlerInstalled;

    private final File logDir;
    private final Object lock = new Object();

    private DiagLogger(Context context) {
        this(new File(context.getApplicationContext().getFilesDir(), "logs"));
    }
    DiagLogger(File directory) {
        logDir = directory;
        if (!logDir.isDirectory()) logDir.mkdirs();
    }

    void installCrashHandler() {
        synchronized (DiagLogger.class) {
            if (crashHandlerInstalled) return;
            Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
                try { error("CRASH", "UNCAUGHT", error.getClass().getSimpleName()); }
                finally { if (previous != null) previous.uncaughtException(thread, error); }
            });
            crashHandlerInstalled = true;
        }
    }

    static DiagLogger get(Context context) {
        DiagLogger cur = instance;
        if (cur != null) return cur;
        synchronized (DiagLogger.class) {
            if (instance == null) instance = new DiagLogger(context);
            return instance;
        }
    }

    String directoryPath() {
        return logDir.getAbsolutePath();
    }

    private File todayFile() {
        String day = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        return new File(logDir, "lingxi-errors-" + day + ".log");
    }

    void warn(String module, String message, String detail) {
        write("WARN", module, message, detail);
    }

    void error(String module, String message, String detail) {
        write("ERROR", module, message, detail);
    }

    void info(String module, String message, String detail) {
        write("INFO", module, message, detail);
    }

    // Bridge arguments are untrusted: keep a category and source location, never user text or stacks.
    void webError(String module,String message,String detail) {
        String mod="web";
        if(module!=null&&module.matches("web|promise|settings|diag|avatar|call|chat|speech|vision|ime"))mod=module;
        String sample=message==null?"":message.substring(0,Math.min(1024,message.length()));
        String category="SCRIPT_ERROR";
        String[] known={"TypeError","ReferenceError","SyntaxError","RangeError","AbortError","NetworkError","SecurityError"};
        for(String kind:known)if(sample.contains(kind)){category=kind;break;}
        if("openWifiSettings failed".equals(sample))category="WIFI_SETTINGS_FAILED";
        if("clearDiagLogs failed".equals(sample))category="LOG_CLEAR_FAILED";
        String source=detail==null?"":detail.substring(0,Math.min(2048,detail.length()));
        java.util.regex.Matcher location=java.util.regex.Pattern.compile("(?:^|[/\\s(])([A-Za-z0-9_-]{1,64}\\.js):([0-9]{1,7})(?::([0-9]{1,7}))?").matcher(source);
        String where=location.find()?location.group(1)+":"+location.group(2)+(location.group(3)==null?"":":"+location.group(3)):"unknown";
        error("WEB/"+mod,category,"source="+where);
    }

    private static String sanitize(String raw, int maxLen) {
        if (raw == null) return "";
        String s = raw.replace('\r', ' ').replace('\n', ' ').trim();
        s = s.replaceAll("(?i)bearer\\s+[^\\s,;]+", "Bearer [REDACTED]");
        // Scrub potential secrets/tokens defensively
        s = s.replaceAll("(?i)(password|passwd|pwd|token|secret|apikey|api_key|authorization|bearer)\\s*[:=]\\s*\\S+", "$1=[REDACTED]");
        if (s.length() > maxLen) s = s.substring(0, maxLen) + "...";
        return s;
    }

    private void write(String level, String module, String message, String detail) {
        String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
        String mod = sanitize(module == null ? "APP" : module, 32);
        String msg = sanitize(message, 240);
        String det = sanitize(detail, 320);
        String line = "[" + ts + "] [" + level + "] [" + mod + "] " + msg + (det.isEmpty() ? "" : " | " + det) + "\n";

        synchronized (lock) {
            try {
                if (!logDir.isDirectory()) logDir.mkdirs();
                File f = todayFile();
                if (f.isFile() && f.length() > MAX_FILE_BYTES) {
                    File rotated = new File(logDir, f.getName() + ".1");
                    if (rotated.exists()) rotated.delete();
                    f.renameTo(rotated);
                }
                try (FileOutputStream fos = new FileOutputStream(f, true)) {
                    fos.write(line.getBytes(StandardCharsets.UTF_8));
                }
                pruneOldFiles();
            } catch (Exception ignored) {}
        }
    }

    private void pruneOldFiles() {
        File[] files = logDir.listFiles((dir, name) -> name.startsWith("lingxi-errors-"));
        if (files == null || files.length <= MAX_KEEP_FILES) return;
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = MAX_KEEP_FILES; i < files.length; i++) {
            files[i].delete();
        }
    }

    JSONObject recent(int maxLines) {
        JSONObject out = new JSONObject();
        JSONArray lines = new JSONArray();
        int totalFiles = 0;
        synchronized (lock) {
            try {
                File[] files = logDir.listFiles((dir, name) -> name.startsWith("lingxi-errors-"));
                if (files != null && files.length > 0) {
                    totalFiles = files.length;
                    Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                    List<String> collected = new ArrayList<>();
                    for (File f : files) {
                        List<String> fileLines = new ArrayList<>();
                        try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                            String l;
                            while ((l = br.readLine()) != null) {
                                if (!l.trim().isEmpty()) fileLines.add(l);
                            }
                        } catch (Exception ignored) {}
                        for (int i = fileLines.size() - 1; i >= 0 && collected.size() < maxLines; i--) {
                            collected.add(fileLines.get(i));
                        }
                        if (collected.size() >= maxLines) break;
                    }
                    for (String l : collected) lines.put(l);
                }
                out.put("dir", directoryPath());
                out.put("files", totalFiles);
                out.put("count", lines.length());
                out.put("lines", lines);
            } catch (Exception ignored) {}
        }
        return out;
    }

    void clear() {
        synchronized (lock) {
            try {
                File[] files = logDir.listFiles((dir, name) -> name.startsWith("lingxi-errors-"));
                if (files != null) {
                    for (File f : files) f.delete();
                }
            } catch (Exception ignored) {}
        }
    }
}
