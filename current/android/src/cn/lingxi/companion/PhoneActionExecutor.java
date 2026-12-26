package cn.lingxi.companion;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.view.Window;
import android.view.WindowManager;
import org.json.JSONObject;

/**
 * Executes phone app_action descriptors from the IoT gateway.
 * Single owner for brightness: writes BOTH Settings.System and the Activity window.
 * Never shells out; never needs root for torch/volume/vibrate/battery.
 */
final class PhoneActionExecutor {
    private final Context app;
    private volatile Window window; // optional Activity window for brightness overlay
    private String torchCameraId;
    private boolean torchOn;

    PhoneActionExecutor(Context context) {
        this.app = context.getApplicationContext();
    }

    void attachWindow(Window window) {
        this.window = window;
    }

    JSONObject execute(JSONObject action) throws Exception {
        if (action == null) throw new IllegalArgumentException("no_action");
        String type = action.optString("type", "");
        String op = action.optString("op", "");
        switch (type) {
            case "torch":
                return torch(op);
            case "brightness":
                return brightness(op, action);
            case "volume":
                return volume(op, action);
            case "vibrate":
                return vibrate(action.optInt("ms", 300));
            case "battery":
                return battery();
            default:
                throw new IllegalArgumentException("unknown_app_action:" + type);
        }
    }

    private JSONObject torch(String op) throws CameraAccessException {
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        String id = torchCameraId();
        if (id == null) throw new IllegalStateException("no_torch_camera");
        if ("read".equals(op)) {
            return ApiEngine.object("power", torchOn ? "on" : "off");
        }
        boolean on = "on".equals(op);
        cm.setTorchMode(id, on);
        torchOn = on;
        return ApiEngine.object("power", on ? "on" : "off");
    }

    private String torchCameraId() throws CameraAccessException {
        if (torchCameraId != null) return torchCameraId;
        CameraManager cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics c = cm.getCameraCharacteristics(id);
            Boolean flash = c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            Integer facing = c.get(CameraCharacteristics.LENS_FACING);
            if (flash != null && flash && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                torchCameraId = id;
                return id;
            }
        }
        for (String id : cm.getCameraIdList()) {
            Boolean flash = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            if (flash != null && flash) {
                torchCameraId = id;
                return id;
            }
        }
        return null;
    }

    private JSONObject brightness(String op, JSONObject action) throws Exception {
        int min = action.optInt("min", 1);
        int max = action.optInt("max", 255);
        if (max <= min) max = min + 254;
        int raw = Settings.System.getInt(app.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, (min + max) / 2);
        int cur = Math.max(1, Math.min(100, Math.round((raw - min) * 100f / (max - min))));
        if ("read".equals(op)) {
            int mode = Settings.System.getInt(app.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
            return ApiEngine.object("brightness", cur).put("auto", mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC).put("raw", raw);
        }
        int target = cur;
        if ("set_brightness".equals(op)) target = action.getInt("value");
        else if ("brightness_up".equals(op)) target = cur + 20;
        else if ("brightness_down".equals(op)) target = cur - 20;
        if (target > 100) target = 100;
        if (target < 5) target = 5;
        int newRaw = min + Math.round((max - min) * (target / 100f));
        // Single owner: system + window together (DeepSeek P2/P0 brightness ownership).
        try {
            Settings.System.putInt(app.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(app.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, newRaw);
        } catch (Exception ignored) { /* WRITE_SETTINGS may be missing; window path still helps in-kiosk */ }
        final Window currentWindow = window;
        if (currentWindow != null) {
            final float fraction = Math.max(0.05f, Math.min(1f, target / 100f));
            java.util.concurrent.FutureTask<Void> update = new java.util.concurrent.FutureTask<>(()->{
                WindowManager.LayoutParams lp = currentWindow.getAttributes();
                lp.screenBrightness = fraction;
                currentWindow.setAttributes(lp);
                return null;
            });
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) update.run();
            else new android.os.Handler(android.os.Looper.getMainLooper()).post(update);
            try { update.get(500, java.util.concurrent.TimeUnit.MILLISECONDS); }
            catch (Exception failure) { update.cancel(false); throw failure; }
        }
        return ApiEngine.object("brightness", target).put("previous", cur).put("auto", false);
    }

    private JSONObject volume(String op, JSONObject action) throws Exception {
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        int stream = action.optInt("stream", AudioManager.STREAM_MUSIC);
        int cur = am.getStreamVolume(stream);
        int hi = am.getStreamMaxVolume(stream);
        int lo = 0;
        if (hi <= lo) hi = lo + 15;
        int pct = Math.round((cur - lo) * 100f / (hi - lo));
        if ("read".equals(op)) return ApiEngine.object("volume", pct).put("level", cur).put("max", hi);
        int target = cur;
        int step = Math.max(1, Math.round((hi - lo) * 0.2f));
        if ("set_volume".equals(op)) target = lo + Math.round((hi - lo) * (action.getInt("value") / 100f));
        else if ("volume_up".equals(op)) target = cur + step;
        else if ("volume_down".equals(op)) target = cur - step;
        else if ("mute".equals(op)) target = lo;
        if (target > hi) target = hi;
        if (target < lo) target = lo;
        if (target != cur) am.setStreamVolume(stream, target, 0);
        int newPct = Math.round((target - lo) * 100f / (hi - lo));
        return ApiEngine.object("volume", newPct).put("level", target).put("max", hi).put("previous", pct);
    }

    @SuppressWarnings("deprecation")
    private JSONObject vibrate(int ms) {
        if (ms < 30) ms = 30;
        if (ms > 2000) ms = 2000;
        Vibrator v = (Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
        if (v != null) {
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
            else v.vibrate(ms);
        }
        return ApiEngine.object("vibrated_ms", ms);
    }

    private JSONObject battery() throws Exception {
        Intent bat = app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (bat == null) throw new IllegalStateException("battery_unavailable");
        int level = bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int pct = scale > 0 ? Math.round(level * 100f / scale) : level;
        int status = bat.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
        int temp = bat.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        String statusName = "Unknown";
        boolean charging = false;
        if (status == BatteryManager.BATTERY_STATUS_CHARGING) { statusName = "Charging"; charging = true; }
        else if (status == BatteryManager.BATTERY_STATUS_FULL) { statusName = "Full"; charging = true; }
        else if (status == BatteryManager.BATTERY_STATUS_DISCHARGING) statusName = "Discharging";
        else if (status == BatteryManager.BATTERY_STATUS_NOT_CHARGING) statusName = "NotCharging";
        return ApiEngine.object("level", pct).put("temp_c", temp / 10.0).put("status", statusName).put("charging", charging);
    }
}
