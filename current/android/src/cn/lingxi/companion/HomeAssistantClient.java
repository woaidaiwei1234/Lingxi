package cn.lingxi.companion;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Uses the Home Assistant REST API. Xiaomi account authorization stays in Home Assistant. */
final class HomeAssistantClient {
    private static final String CREDENTIAL = "home-assistant-v1";
    private static final int TIMEOUT_MS = 3000;
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;
    private final CredentialStore credentials;
    private volatile Connection saved;

    private static final class Connection {
        final String address;
        final String token;

        Connection(String address, String token) {
            this.address = address;
            this.token = token;
        }
    }

    private static final class Failure extends IOException {
        final int status;

        Failure(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    HomeAssistantClient(CredentialStore credentials) {
        this.credentials = credentials;
        try {
            JSONObject previous = new JSONObject(credentials.get(CREDENTIAL));
            saved = connection(previous.optString("address"), previous.optString("token"));
        } catch (Exception unavailable) {
            saved = null;
        }
    }

    ApiEngine.Result handle(String route, JSONObject body, ApiEngine.Call call) {
        try {
            switch (route) {
                case "iot-ha-overview":
                    return list(call);
                case "iot-ha-connect":
                    return new ApiEngine.Result(200, connect(body, call));
                case "iot-ha-disconnect":
                    return new ApiEngine.Result(200, disconnect());
                case "iot-ha-power":
                    JSONObject result = power(body, call);
                    return new ApiEngine.Result(result.optBoolean("confirmed") ? 200 : 202, result);
                default:
                    return ApiEngine.error(404, "物联操作不可用。", false);
            }
        } catch (Failure failure) {
            return ApiEngine.error(failure.status, failure.getMessage(), false);
        } catch (Exception unavailable) {
            return ApiEngine.error(503, "Home Assistant 暂时不可达，请检查地址、网络和证书。", false);
        }
    }

    private static Connection connection(String address, String token) throws Failure {
        URI uri;
        try {
            uri = URI.create(address.trim());
        } catch (IllegalArgumentException invalid) {
            throw new Failure(400, "请输入有效的 Home Assistant 地址。");
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        String path = uri.getRawPath();
        int port = uri.getPort();
        if (host == null || scheme == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null || (path != null && !path.isEmpty() && !"/".equals(path))
                || port == 0 || port > 65535) {
            throw new Failure(400, "请输入 Home Assistant 的根地址，可包含端口。");
        }
        scheme = scheme.toLowerCase(Locale.ROOT);
        host = host.toLowerCase(Locale.ROOT);
        if (!"https".equals(scheme)
                && !("http".equals(scheme) && ("127.0.0.1".equals(host) || "localhost".equals(host)))) {
            throw new Failure(400, "网络地址请使用 HTTPS。USB 调试可使用 HTTP 回环地址。");
        }
        String key = token.trim();
        if (!key.matches("[A-Za-z0-9._~-]{24,4096}")) {
            throw new Failure(400, "请填写 Home Assistant 的长期访问令牌。");
        }
        return new Connection(scheme + "://" + host + (port == -1 ? "" : ":" + port), key);
    }

    private synchronized JSONObject connect(JSONObject body, ApiEngine.Call call) throws Exception {
        Connection candidate = connection(body.optString("address"), body.optString("token"));
        JSONObject verified = overview(candidate, call);
        if (call.cancelled) throw new Failure(499, "连接已取消。");
        try {
            credentials.put(CREDENTIAL, new JSONObject().put("address", candidate.address)
                    .put("token", candidate.token).toString());
        } catch (Exception error) {
            throw new Failure(500, "未能保存 Home Assistant 连接。");
        }
        saved = candidate;
        return verified;
    }

    private synchronized JSONObject disconnect() throws Exception {
        try {
            credentials.put(CREDENTIAL, "");
        } catch (Exception error) {
            throw new Failure(500, "未能移除 Home Assistant 连接。");
        }
        saved = null;
        return disconnected();
    }

    private static JSONObject disconnected() throws Exception {
        return new JSONObject().put("configured", false).put("devices", new JSONArray());
    }

    private ApiEngine.Result list(ApiEngine.Call call) throws Exception {
        Connection config = saved;
        try {
            return new ApiEngine.Result(200, overview(config, call));
        } catch (Exception error) {
            String message = error instanceof Failure ? error.getMessage() : "暂时无法读取中枢状态，请检查网络。";
            return new ApiEngine.Result(200, disconnected().put("configured", true)
                    .put("address", config.address).put("error", message));
        }
    }

    private static JSONObject overview(Connection config, ApiEngine.Call call) throws Exception {
        if (config == null) return disconnected();
        JSONArray states = new JSONArray(request(config, "/api/states", null, call));
        JSONArray devices = new JSONArray();
        for (int index = 0; index < states.length(); index++) {
            JSONObject state = states.optJSONObject(index);
            if (state == null) continue;
            JSONObject device = device(state);
            if (device != null) devices.put(device);
        }
        return new JSONObject().put("configured", true).put("address", config.address).put("devices", devices);
    }

    private static JSONObject device(JSONObject state) throws Exception {
        String entity = state.optString("entity_id");
        JSONObject attributes = state.optJSONObject("attributes");
        if (attributes == null) return null;
        String kind;
        if (entity.matches("(light|switch)\\.[a-z0-9_]+")) {
            kind = entity.substring(0, entity.indexOf('.'));
        } else if (entity.matches("sensor\\.[a-z0-9_]+")) {
            kind = attributes.optString("device_class");
            if (!"temperature".equals(kind) && !"humidity".equals(kind)) return null;
        } else {
            return null;
        }
        String value = state.optString("state");
        boolean power = "light".equals(kind) || "switch".equals(kind);
        boolean available = power ? "on".equals(value) || "off".equals(value)
                : !value.isEmpty() && !"unknown".equals(value) && !"unavailable".equals(value);
        return new JSONObject().put("entityId", entity).put("name", attributes.optString("friendly_name", entity))
                .put("kind", kind).put("available", available).put("state", value)
                .put("unit", attributes.optString("unit_of_measurement"));
    }

    private synchronized JSONObject power(JSONObject body, ApiEngine.Call call) throws Exception {
        Connection config = saved;
        if (config == null) throw new Failure(409, "请先连接 Home Assistant。");
        String entity = body.optString("entityId");
        String desired = body.optString("state");
        if (!entity.matches("(light|switch)\\.[a-z0-9_]{1,200}")
                || (!"on".equals(desired) && !"off".equals(desired))) {
            throw new Failure(400, "该设备或操作不受支持。");
        }
        String statePath = "/api/states/" + entity;
        JSONObject current = device(new JSONObject(request(config, statePath, null, call)));
        if (current == null || !entity.equals(current.optString("entityId")) || !current.optBoolean("available")) {
            throw new Failure(409, "设备当前离线或状态未知，请刷新列表。");
        }
        if (desired.equals(current.optString("state"))) return powerResult(true, current);

        String domain = entity.substring(0, entity.indexOf('.'));
        String actionPath = "/api/services/" + domain + "/turn_" + desired;
        try {
            request(config, actionPath, new JSONObject().put("entity_id", entity), call);
        } catch (Failure rejected) {
            if (rejected.status < 500) throw rejected;
            // After an upstream error the action may still have reached the device.
        } catch (IOException uncertain) {
            // Read state below. Never automatically send a second write.
        }

        JSONObject latest = null;
        for (int attempt = 0; attempt < 3 && !call.cancelled; attempt++) {
            if (attempt > 0) Thread.sleep(300);
            try {
                JSONObject observed = device(new JSONObject(request(config, statePath, null, call)));
                if (observed != null && entity.equals(observed.optString("entityId"))) {
                    latest = observed;
                    if (desired.equals(latest.optString("state"))) return powerResult(true, latest);
                }
            } catch (Exception unavailable) {
                break;
            }
        }
        return powerResult(false, latest);
    }

    private static JSONObject powerResult(boolean confirmed, JSONObject device) throws Exception {
        return new JSONObject().put("confirmed", confirmed).put("device", device == null ? JSONObject.NULL : device);
    }

    private static String request(Connection config, String path, JSONObject payload, ApiEngine.Call call)
            throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(config.address + path).openConnection();
        try {
            call.attach(connection);
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Authorization", "Bearer " + config.token);
            connection.setRequestProperty("Accept", "application/json");
            if (payload != null) {
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = connection.getOutputStream()) { out.write(bytes); }
            }
            int status = connection.getResponseCode();
            if (status == 401 || status == 403) throw new Failure(401, "访问令牌无效或没有权限，请检查中枢授权。");
            if (status == 404) throw new Failure(404, "找不到该设备或 Home Assistant 接口。");
            if (status != 200) throw new Failure(502, "中枢暂时无法处理请求，请检查连接。");
            try (InputStream in = connection.getInputStream()) {
                return ApiEngine.read(in, MAX_RESPONSE_BYTES);
            }
        } finally {
            call.detach(connection);
            connection.disconnect();
        }
    }
}
