package cn.lingxi.companion;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Base64;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.FileReader;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Single-device local account authentication, OOBE progress, and boot-cycle session gating.
 * - Uses PBKDF2-HMAC-SHA256 (100k iterations + 24-byte random salt).
 * - Tracks Linux kernel boot_id so every reboot requires fresh login, while screen wake
 *   and process recreation within the same boot cycle preserve the authenticated session.
 * - Preserves existing 0.9.4 user data on upgrade (nickname stays as display profile only).
 */
final class AuthStore {
    private static final String PREFS = "lingxi-auth-v1";
    private final Context context;
    private final SharedPreferences prefs;
    private final String bootId;
    private boolean loggedIn;
    private long sessionVersion;

    AuthStore(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        bootId = currentBootId();
        loggedIn = hasAccount() && !bootId.isEmpty()
                && bootId.equals(prefs.getString("auth_boot_id", ""));
    }

    String currentBootId() {
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/sys/kernel/random/boot_id"))) {
            String line = br.readLine();
            if (line != null && !line.trim().isEmpty()) return "bid:" + line.trim();
        } catch (Exception ignored) {}
        int bootCount = Settings.Global.getInt(context.getContentResolver(), "boot_count", -1);
        return bootCount >= 0 ? "bc:" + bootCount : "";
    }

    boolean hasAccount() {
        return !prefs.getString("username", "").isEmpty()
                && !prefs.getString("password_hash", "").isEmpty()
                && !prefs.getString("password_salt", "").isEmpty();
    }

    boolean isOobeCompleted() {
        return prefs.getBoolean("oobe_completed", false);
    }

    synchronized boolean isLoggedIn() {
        return loggedIn;
    }

    synchronized long session() {
        return loggedIn ? sessionVersion : -1;
    }

    synchronized boolean isCurrent(long session) {
        return loggedIn && session == sessionVersion;
    }

    /** Detect existing 0.9.4 data so upgrade preserves all data and skips unnecessary steps. */
    boolean hasLegacyData() {
        try {
            CredentialStore cs = new CredentialStore(context);
            if (!cs.get("deepseek").isEmpty() || !cs.get("call-server-token").isEmpty()) return true;
            MemoryStore ms = new MemoryStore(context);
            if (!ms.load().isEmpty()) return true;
            SharedPreferences ai = context.getSharedPreferences("lingxi-ai", Context.MODE_PRIVATE);
            if (ai.contains("provider") || ai.contains("model")) return true;
        } catch (Exception ignored) {}
        return false;
    }

    JSONObject snapshot() {
        JSONObject out = new JSONObject();
        try {
            boolean hasAcc = hasAccount();
            boolean oobeDone = isOobeCompleted();
            boolean loggedIn = isLoggedIn();
            boolean legacy = !hasAcc && hasLegacyData();
            long lockRemain = Math.max(0L, prefs.getLong("locked_until", 0L) - System.currentTimeMillis());

            out.put("hasAccount", hasAcc);
            out.put("oobeCompleted", oobeDone);
            out.put("loggedIn", loggedIn);
            out.put("upgradeFromLegacy", legacy);
            out.put("oobeStep", prefs.getString("oobe_step", legacy ? "account" : "welcome"));
            out.put("username", prefs.getString("username", ""));
            out.put("displayName", prefs.getString("display_name", ""));
            out.put("locale", prefs.getString("locale", "zh-CN"));
            out.put("region", prefs.getString("region", "中国大陆"));
            out.put("lockedSeconds", (int) ((lockRemain + 999L) / 1000L));
            out.put("failures", prefs.getInt("failures", 0));
        } catch (Exception ignored) {}
        return out;
    }

    void saveOobeProgress(String step, String locale, String region) {
        SharedPreferences.Editor ed = prefs.edit();
        if (step != null && !step.isEmpty()) ed.putString("oobe_step", step);
        if (locale != null && !locale.isEmpty()) ed.putString("locale", locale);
        if (region != null && !region.isEmpty()) ed.putString("region", region);
        ed.commit();
    }

    void updateDisplayName(String displayName) {
        String clean = displayName == null ? "" : displayName.trim();
        if (clean.length() > 24) clean = clean.substring(0, 24);
        prefs.edit().putString("display_name", clean).commit();
    }

    synchronized JSONObject createAccount(String username, String password, String displayName) {
        if (prefs.contains("username") || prefs.contains("password_hash")
                || prefs.contains("password_salt") || isOobeCompleted()) {
            return result(false, "本机已配置账号，请登录。");
        }
        String u = username == null ? "" : username.trim();
        String p = password == null ? "" : password;
        String d = displayName == null ? "" : displayName.trim();
        if (u.length() < 2 || u.length() > 24 || u.matches(".*[\\u0000-\\u001f\\u007f].*")) {
            return result(false, "账号长度需为 2～24 个字符。");
        }
        if (p.length() < 6 || p.length() > 64) {
            return result(false, "密码长度需为 6～64 位。");
        }
        if (d.isEmpty()) d = u;
        if (d.length() > 24) d = d.substring(0, 24);

        try {
            byte[] salt = new byte[24];
            new SecureRandom().nextBytes(salt);
            byte[] hash = derive(p, salt);
            boolean saved = prefs.edit()
                    .putString("username", u)
                    .putString("display_name", d)
                    .putString("password_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                    .putString("password_hash", Base64.encodeToString(hash, Base64.NO_WRAP))
                    .putBoolean("oobe_completed", true)
                    .putString("oobe_step", "login")
                    .putInt("failures", 0)
                    .putLong("locked_until", 0L)
                    .remove("auth_boot_id") // Require explicit login step after account creation
                    .commit();
            return saved ? result(true, "本地账号已创建，请使用新账号登录。")
                    : result(false, "保存账号凭据失败，请重试。");
        } catch (Exception e) {
            return result(false, "保存账号凭据失败，请重试。");
        }
    }

    synchronized JSONObject login(String username, String password) {
        long now = System.currentTimeMillis();
        long lockedUntil = prefs.getLong("locked_until", 0L);
        if (lockedUntil > now) {
            int sec = (int) ((lockedUntil - now + 999L) / 1000L);
            return result(false, "密码错误次数过多，请 " + sec + " 秒后重试。");
        }
        if (!hasAccount()) {
            return result(false, "尚未创建本地账号，请先完成首次配置。");
        }
        String u = username == null ? "" : username.trim();
        String p = password == null ? "" : password;
        String storedUser = prefs.getString("username", "");

        boolean ok = storedUser.equals(u) && verifyPassword(p);
        if (ok) {
            boolean saved = prefs.edit()
                    .putString("auth_boot_id", bootId)
                    .putBoolean("oobe_completed", true)
                    .putInt("failures", 0)
                    .putLong("locked_until", 0L)
                    .commit();
            if (!saved) return result(false, "无法保存登录状态，请重试。");
            if (!loggedIn) sessionVersion++;
            loggedIn = true;
            return result(true, "登录成功。");
        }

        int failures = (lockedUntil > 0 ? 0 : prefs.getInt("failures", 0)) + 1;
        long nextLock = failures >= 5 ? now + 30000L : 0L;
        prefs.edit().putInt("failures", failures).putLong("locked_until", nextLock).commit();
        if (failures >= 5) {
            return result(false, "账号或密码不正确，已锁定 30 秒。");
        }
        return result(false, "账号或密码不正确，还可重试 " + (5 - failures) + " 次。");
    }

    synchronized JSONObject changePassword(String oldPassword, String newPassword) {
        if (!isLoggedIn()) return result(false, "请先登录后再修改密码。");
        JSONObject verified = reauthenticate(oldPassword);
        if (!verified.optBoolean("ok")) return verified;
        String p = newPassword == null ? "" : newPassword;
        if (p.length() < 6 || p.length() > 64) {
            return result(false, "新密码长度需为 6～64 位。");
        }
        try {
            byte[] salt = new byte[24];
            new SecureRandom().nextBytes(salt);
            byte[] hash = derive(p, salt);
            boolean saved = prefs.edit()
                    .putString("password_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                    .putString("password_hash", Base64.encodeToString(hash, Base64.NO_WRAP))
                    .putInt("failures", 0)
                    .putLong("locked_until", 0L)
                    .commit();
            return saved ? result(true, "登录密码已更新。")
                    : result(false, "无法保存新密码，请重试。");
        } catch (Exception e) {
            return result(false, "修改密码失败，请重试。");
        }
    }

    synchronized JSONObject reauthenticate(String password) {
        if (!loggedIn) return result(false, "请先登录灵犀。");
        return login(prefs.getString("username", ""), password);
    }

    synchronized boolean lockSession() {
        loggedIn = false;
        sessionVersion++;
        return prefs.edit().remove("auth_boot_id").commit();
    }

    private boolean verifyPassword(String password) {
        if (password.length() < 6 || password.length() > 64) return false;
        try {
            byte[] salt = Base64.decode(prefs.getString("password_salt", ""), Base64.NO_WRAP);
            byte[] expected = Base64.decode(prefs.getString("password_hash", ""), Base64.NO_WRAP);
            if (salt.length == 0 || expected.length == 0) return false;
            return MessageDigest.isEqual(expected, derive(password, salt));
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] derive(String password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 100000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    private JSONObject result(boolean ok, String message) {
        JSONObject obj = snapshot();
        try {
            obj.put("ok", ok);
            obj.put("message", message);
        } catch (Exception ignored) {}
        return obj;
    }
}
