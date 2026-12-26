package cn.lingxi.companion;

import android.content.Context;
import android.os.SystemClock;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** One offline decoder, shared by the WebView and the Android input service. */
final class LingxiPinyinEngine {
    static final int MAX_PINYIN = 32;
    private static final int MAX_CANDIDATES = 42;
    private static final int MAX_CONTEXT = 7;
    private static final long DICTIONARY_LENGTH = 1068442;
    private static final String DICTIONARY = "pinyin/dict_pinyin.dat";
    private static final String DICTIONARY_HASH = "6bf0bbde4e3134cce38d08524a9f4dc1af40435243c8e36b38eb68d1e14462b2";
    private static final Pattern PINYIN = Pattern.compile("[a-z][a-z']{0,31}");
    private static final Object ENGINE_LOCK = new Object();
    private static final ExecutorService DECODER = Executors.newSingleThreadExecutor(
            runnable -> new Thread(runnable, "lingxi-pinyin"));
    private static boolean ready;
    private static long retryAt;

    static final class Candidate {
        final String text;
        final int consumed;

        Candidate(String text, int consumed) {
            this.text = text;
            this.consumed = consumed;
        }
    }

    static final class Result {
        final String composing;
        final List<Candidate> candidates;
        final boolean available;

        Result(String composing, List<Candidate> candidates, boolean available) {
            this.composing = composing;
            this.candidates = candidates;
            this.available = available;
        }

        JSONObject toJson() {
            JSONArray words = new JSONArray();
            try {
                for (Candidate candidate : candidates) {
                    words.put(new JSONObject().put("text", candidate.text)
                            .put("consumed", candidate.consumed));
                }
                return new JSONObject().put("composing", composing)
                        .put("candidates", words).put("available", available);
            } catch (JSONException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
    }

    interface Callback {
        void accept(Result result);
    }

    /** Superseded requests are discarded before entering the native engine when possible. */
    static final class Session {
        private final Context context;
        private final AtomicInteger generation = new AtomicInteger();

        Session(Context context) {
            this.context = context.getApplicationContext();
        }

        void warmUp() {
            DECODER.execute(() -> {
                synchronized (ENGINE_LOCK) {
                    initialize(context);
                }
            });
        }

        void cancel() {
            generation.incrementAndGet();
        }

        void request(String raw, String history, Callback callback) {
            int ticket = generation.incrementAndGet();
            DECODER.execute(() -> {
                if (ticket != generation.get()) return;
                Result result = lookup(raw, history);
                if (ticket == generation.get()) callback.accept(result);
            });
        }

        Result lookup(String raw, String history) {
            String pinyin = raw != null && raw.length() <= MAX_PINYIN
                    && PINYIN.matcher(raw).matches() ? raw : "";
            String suffix = pinyin.isEmpty() ? contextSuffix(history) : "";
            synchronized (ENGINE_LOCK) {
                initialize(context);
                return decode(pinyin, suffix);
            }
        }
    }

    static String contextSuffix(String text) {
        if (text == null || text.isEmpty()) return "";
        int end = text.length();
        int start = end;
        while (start > 0 && end - start < MAX_CONTEXT) {
            char ch = text.charAt(start - 1);
            if (ch < '\u3400' || ch > '\u9fff') break;
            start--;
        }
        return text.substring(start, end);
    }

    private static void initialize(Context context) {
        if (ready || SystemClock.elapsedRealtime() < retryAt) return;
        try {
            System.loadLibrary("lingxi_pinyin");
            File cache = new File(context.getCacheDir(), "aosp-pinyin-6bf0bbde.dat");
            if (!validDictionary(cache)) {
                File temp = File.createTempFile("pinyin-", ".tmp", context.getCacheDir());
                try (InputStream asset = context.getAssets().open("private/" + DICTIONARY)) {
                    Files.copy(asset, temp.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    if (!validDictionary(temp)) throw new IOException("Pinyin dictionary checksum");
                    Files.move(temp.toPath(), cache.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    temp.delete();
                }
            }
            ready = nativeOpen(cache.getAbsolutePath());
        } catch (Exception | LinkageError unavailable) {
            ready = false;
        }
        if (!ready) retryAt = SystemClock.elapsedRealtime() + 5000;
    }

    private static boolean validDictionary(File file) throws Exception {
        if (file.length() != DICTIONARY_LENGTH) return false;
        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        try (InputStream input = Files.newInputStream(file.toPath())) {
            byte[] buffer = new byte[16384];
            for (int count; (count = input.read(buffer)) != -1;) sha256.update(buffer, 0, count);
        }
        StringBuilder actual = new StringBuilder(64);
        for (byte value : sha256.digest()) {
            actual.append(Character.forDigit((value >>> 4) & 15, 16));
            actual.append(Character.forDigit(value & 15, 16));
        }
        return DICTIONARY_HASH.contentEquals(actual);
    }

    private static Result decode(String pinyin, String history) {
        if (!ready) return new Result(pinyin, Collections.emptyList(), false);
        List<Candidate> candidates = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        String display = pinyin;
        if (!pinyin.isEmpty()) {
            int[] consumed = new int[MAX_CANDIDATES];
            String[] words = nativeSearch(pinyin, consumed);
            if (words != null) {
                display = words[0];
                for (int i = 1; i < words.length; i++) {
                    if (consumed[i - 1] > 0 && words[i] != null && seen.add(words[i])) {
                        candidates.add(new Candidate(words[i], consumed[i - 1]));
                    }
                }
            }
        } else if (!history.isEmpty()) {
            String[] words = nativePredict(history);
            if (words != null) {
                for (String word : words) {
                    if (word != null && !word.isEmpty() && seen.add(word)) {
                        candidates.add(new Candidate(word, 0));
                    }
                }
            }
        }
        return new Result(display, candidates, true);
    }

    private static native boolean nativeOpen(String dictionaryPath);
    private static native String[] nativeSearch(String pinyin, int[] consumed);
    private static native String[] nativePredict(String context);
}
