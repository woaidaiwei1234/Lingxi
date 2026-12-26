package cn.lingxi.companion;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;
import org.json.JSONObject;

/**
 * Lightweight physical motion & posture detector for desk-companion interactions:
 * - Shake gesture (2 acceleration spikes within 700ms, 2.6s cooldown) -> character dizzy reaction.
 * - Face-down posture (z < -7.8 m/s^2 sustained for 1.1s) -> instant quiet / sleep hush.
 * Only active while Activity is resumed & authenticated; zero background drain.
 */
final class DeviceMotionController implements SensorEventListener {
    interface Listener {
        void onMotion(JSONObject event);
    }

    private static final float SHAKE_G_THRESHOLD = 2.15f;
    private static final long SHAKE_WINDOW_MS = 700L;
    private static final long SHAKE_COOLDOWN_MS = 2600L;
    private static final float FACE_DOWN_Z = -7.8f;
    private static final float FACE_UP_Z = -4.2f;
    private static final long FACE_DOWN_HOLD_MS = 1100L;

    private final SensorManager sensorManager;
    private final Sensor accelerometer;
    private Listener listener;
    private boolean registered;

    private long firstSpikeMs = 0L;
    private long lastShakeEmitMs = 0L;
    private long faceDownSinceMs = 0L;
    private boolean faceDownActive = false;

    DeviceMotionController(Context context) {
        this.sensorManager = (SensorManager) context.getApplicationContext().getSystemService(Context.SENSOR_SERVICE);
        this.accelerometer = sensorManager == null ? null : sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
    }

    synchronized void start(Listener l) {
        this.listener = l;
        if (registered || sensorManager == null || accelerometer == null) return;
        firstSpikeMs = 0L;
        faceDownSinceMs = 0L;
        try {
            registered = sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI);
        } catch (Exception ignored) {
            registered = false;
        }
    }

    synchronized void stop() {
        if (!registered || sensorManager == null) return;
        try {
            sensorManager.unregisterListener(this);
        } catch (Exception ignored) {}
        registered = false;
        firstSpikeMs = 0L;
        faceDownSinceMs = 0L;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.values == null || event.values.length < 3) return;
        Listener target = listener;
        if (target == null) return;

        float x = event.values[0];
        float y = event.values[1];
        float z = event.values[2];
        long now = SystemClock.elapsedRealtime();

        float gForce = (float) Math.sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH;
        if (gForce > SHAKE_G_THRESHOLD) {
            if (firstSpikeMs == 0L || now - firstSpikeMs > SHAKE_WINDOW_MS) {
                firstSpikeMs = now;
            } else if (now - firstSpikeMs >= 90L && now - lastShakeEmitMs > SHAKE_COOLDOWN_MS) {
                firstSpikeMs = 0L;
                lastShakeEmitMs = now;
                emit(target, "shake", Math.round(gForce * 100.0) / 100.0, false);
            }
        }

        if (z < FACE_DOWN_Z) {
            if (faceDownSinceMs == 0L) {
                faceDownSinceMs = now;
            } else if (!faceDownActive && now - faceDownSinceMs >= FACE_DOWN_HOLD_MS) {
                faceDownActive = true;
                emit(target, "posture", 0.0, true);
            }
        } else if (z > FACE_UP_Z) {
            faceDownSinceMs = 0L;
            if (faceDownActive) {
                faceDownActive = false;
                emit(target, "posture", 0.0, false);
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private void emit(Listener target, String kind, double intensity, boolean faceDown) {
        JSONObject ev = new JSONObject();
        try {
            ev.put("kind", kind);
            if ("shake".equals(kind)) ev.put("intensity", intensity);
            if ("posture".equals(kind)) ev.put("faceDown", faceDown);
        } catch (Exception ignored) {}
        target.onMotion(ev);
    }
}
