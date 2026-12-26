package cn.lingxi.companion;

import android.content.Context;
import org.json.JSONObject;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Authenticated IoT gateway client. Token from App private files/lingxi-iot/token
 * (synced by Magisk module). Soft prefilter: suspicious → send; never drop phrases
 * the gateway would accept (decision point is the gateway alone).
 */
final class IotClient {
    private static final String BASE = "http://127.0.0.1:18090";
    /** Only the memory-only parse runs on the chat decision path. */
    static final int GATE_TIMEOUT_MS = 120;
    static final int CONTROL_TIMEOUT_MS = 3500;

    private final File tokenFile;
    private String cachedToken = "";
    private long tokenMtime = -1;

    IotClient(Context context) {
        this.tokenFile = new File(context.getFilesDir(), "lingxi-iot/token");
    }

    /** Soft prefilter: only skip clearly non-control chat. When unsure, send. */
    static boolean maybeControl(String text) {
        if (text == null) return false;
        String t = text.trim();
        if (t.isEmpty() || t.length() > 500) return false;
        // Registry aliases are user-defined. A second keyword list cannot safely
        // reject them. Let the bounded, memory-only gateway parse decide.
        return true;
    }

    JSONObject control(String text, String ticket, ApiEngine.Call call) throws Exception {
        JSONObject parsed = post("/v1/parse", new JSONObject().put("text", text), GATE_TIMEOUT_MS, call);
        JSONObject result = parsed == null ? null : parsed.optJSONObject("result");
        if (result == null || !result.optBoolean("control", false)) return null;
        if (!"device".equals(result.optString("kind"))) {
            return post("/v1/control", new JSONObject().put("text", text), GATE_TIMEOUT_MS, call);
        }
        JSONObject intent = result.optJSONObject("intent");
        if (intent == null) return null;
        JSONObject request = new JSONObject(intent.toString());
        if (ticket != null && !ticket.isEmpty()) request.put("confirm_ticket", ticket);
        JSONObject response;
        try {
            response = post("/v1/execute", request, CONTROL_TIMEOUT_MS, call);
            if (response == null) throw new java.io.IOException("gateway unavailable");
        } catch (Exception uncertain) {
            // The command may already have reached the node. Do not retry or
            // fall through to chat as though no device action had been sent.
            return new JSONObject().put("control", true).put("handled", true)
                    .put("error", "execution_status_unknown").put("intent", intent)
                    .put("reply", "设备指令结果暂未确认，请查询设备状态；我不会自动重试。");
        }
        response.put("control", true).put("handled", true).put("intent", intent);
        if ("need_confirm".equals(response.optString("error"))) response.put("need_confirm", true);
        if (!response.optBoolean("ok", false) && !response.has("reply")) {
            response.put("reply", "设备操作未确认成功：" + response.optString("error", "unknown"));
        }
        return response;
    }

    synchronized String token() {
        try {
            if (!tokenFile.isFile()) return "";
            long m = tokenFile.lastModified();
            if (m == tokenMtime && !cachedToken.isEmpty()) return cachedToken;
            byte[] raw = readFile(tokenFile, 128);
            String t = new String(raw, StandardCharsets.UTF_8).trim();
            if (t.length() >= 24) {
                cachedToken = t;
                tokenMtime = m;
                return cachedToken;
            }
        } catch (Exception ignored) {}
        return "";
    }

    JSONObject post(String path, JSONObject payload, int timeoutMs) throws Exception {
        return post(path, payload, timeoutMs, null);
    }

    /** Registry only. Never calls execute/control/state or returns the authentication token. */
    JSONObject overview(ApiEngine.Call call) throws Exception {
        JSONObject health=get("/health",call);
        JSONObject devices=get("/v1/devices",call);
        return new JSONObject().put("connected",true).put("version",health.optString("version",""))
                .put("devices",devices.optJSONArray("devices")==null?new org.json.JSONArray():devices.optJSONArray("devices"));
    }

    private JSONObject get(String path,ApiEngine.Call call) throws Exception {
        String tok=token();
        if(tok.isEmpty())throw new java.io.IOException("gateway token unavailable");
        HttpURLConnection c=(HttpURLConnection)new URL(BASE+path).openConnection();
        try {
            if(call!=null)call.attach(c);
            c.setRequestMethod("GET");c.setConnectTimeout(1200);c.setReadTimeout(1200);
            c.setInstanceFollowRedirects(false);c.setRequestProperty("Authorization","Bearer "+tok);
            if(c.getResponseCode()!=200)throw new java.io.IOException("gateway unavailable");
            try(InputStream in=c.getInputStream()){return new JSONObject(ApiEngine.read(in,65536));}
        } finally {if(call!=null)call.detach(c);c.disconnect();}
    }

    JSONObject post(String path, JSONObject payload, int timeoutMs, ApiEngine.Call call) throws Exception {
        String tok = token();
        if (tok.isEmpty()) return null; // module not synced yet → fall through chat
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + path).openConnection();
        try {
            if (call != null) call.attach(c);
            c.setRequestMethod("POST");
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(false);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setRequestProperty("Authorization", "Bearer " + tok);
            byte[] data = payload.toString().getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(data.length);
            try (OutputStream out = c.getOutputStream()) { out.write(data); }
            int status = c.getResponseCode();
            InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return null;
            if (status == 401) return null; // treat as down for chat fallthrough
            String raw = ApiEngine.read(in, 65536);
            if (raw == null || raw.isEmpty()) return null;
            return new JSONObject(raw);
        } finally {
            if (call != null) call.detach(c);
            c.disconnect();
        }
    }

    private static byte[] readFile(File f, int max) throws Exception {
        try (InputStream in = new java.io.FileInputStream(f)) {
            byte[] buf = new byte[max];
            int n = in.read(buf);
            if (n <= 0) return new byte[0];
            byte[] out = new byte[n];
            System.arraycopy(buf, 0, out, 0, n);
            return out;
        }
    }
}
