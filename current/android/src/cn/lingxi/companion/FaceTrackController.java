package cn.lingxi.companion;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.Face;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Range;
import android.view.Surface;
import android.view.WindowManager;
import org.json.JSONObject;
import java.util.Collections;

/**
 * Hardware ISP Face Gaze Tracking via Camera2 STATISTICS_FACE_DETECT_MODE_SIMPLE.
 * Hardened against silent dropouts:
 * - Queries real hardware-supported AE FPS ranges + FACE_PRIORITY scene mode.
 * - Keeps direction hold (2.2s) so brief head tilts don't snap back.
 * - Includes stall watchdog (auto-restarts once if capture callbacks freeze) & DiagLogger reporting.
 * - Supports pause/resume tracking across onPause/onResume so the button never stays "falsely lit".
 */
final class FaceTrackController {
    interface Listener {
        void onFace(JSONObject event);
    }

    private final Context context;
    private final DiagLogger logger;
    private HandlerThread camThread;
    private Handler camHandler;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader dummyReader;
    private Listener activeListener;
    private volatile boolean active;
    private volatile boolean wantResume;
    private volatile int epoch;
    private volatile boolean closed;
    private long lastEmitMs = 0L;
    private long lastCallbackMs = 0L;
    private boolean lastPresent = false;
    private long lastSeenMs = 0L;
    private int autoRecoveryCount = 0;

    FaceTrackController(Context context) {
        this.context = context.getApplicationContext();
        this.logger = DiagLogger.get(this.context);
    }

    private synchronized Handler handler() {
        if (camThread == null) {
            camThread = new HandlerThread("LingxiFaceTrack");
            camThread.start();
            camHandler = new Handler(camThread.getLooper());
        }
        return camHandler;
    }

    boolean isActive() {
        return active;
    }

    boolean shouldResume() {
        return wantResume && !closed;
    }

    /** Pause hardware camera on Activity.onPause while remembering user intent to auto-resume. */
    synchronized void pauseForLifecycle() {
        boolean wasActive = active || wantResume;
        stopInternal(false);
        wantResume = wasActive;
        if (wasActive && activeListener != null) {
            emitState(activeListener, "waiting", "");
        }
    }

    /** Resume hardware camera on Activity.onResume if user had face tracking enabled. */
    synchronized void resumeFromLifecycle() {
        if (wantResume && !active && !closed && activeListener != null) {
            wantResume = false;
            logger.info("FACE_TRACK", "Auto-resuming face tracking after foreground resume", "");
            start(activeListener);
        }
    }

    synchronized void stop() {
        wantResume = false;
        stopInternal(true);
    }

    private synchronized void endCapture(int capture, Listener listener, String state, String message) {
        if (!active || epoch != capture || closed) return;
        logger.warn("FACE_TRACK", "CAPTURE_ENDED", "state=" + state);
        stopInternal(true);
        emitState(listener, state, message);
    }

    private void stopInternal(boolean clearIntent) {
        if (clearIntent) wantResume = false;
        active = false;
        epoch++;
        lastPresent = false;
        if (camHandler != null) camHandler.removeCallbacksAndMessages(null);
        if (session != null) {
            try { session.stopRepeating(); } catch (Exception ignored) {}
            try { session.close(); } catch (Exception ignored) {}
            session = null;
        }
        if (device != null) {
            try { device.close(); } catch (Exception ignored) {}
            device = null;
        }
        if (dummyReader != null) {
            try { dummyReader.close(); } catch (Exception ignored) {}
            dummyReader = null;
        }
    }

    synchronized void start(Listener listener) {
        if (closed) return;
        stopInternal(true);
        activeListener = listener;
        autoRecoveryCount = 0;
        startInternal(listener);
    }

    private void startInternal(Listener listener) {
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            logger.warn("FACE_TRACK", "Camera permission denied", "");
            emitState(listener, "error", "摄像头权限未开启。");
            return;
        }

        CameraManager mgr = (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        if (mgr == null) {
            logger.error("FACE_TRACK", "CameraManager unavailable", "");
            emitState(listener, "error", "无可用摄像头服务。");
            return;
        }

        String frontId = null;
        Rect activeArray = null;
        int sensorOrientation = 270;
        boolean supportsFace = false;
        boolean supportsFacePriorityScene = false;
        Range<Integer> bestFpsRange = null;

        try {
            for (String id : mgr.getCameraIdList()) {
                CameraCharacteristics cc = mgr.getCameraCharacteristics(id);
                Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT) {
                    frontId = id;
                    activeArray = cc.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                    Integer orient = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    sensorOrientation = orient == null ? 270 : orient;
                    int[] modes = cc.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES);
                    if (modes != null) {
                        for (int m : modes) {
                            if (m == CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE
                                    || m == CaptureRequest.STATISTICS_FACE_DETECT_MODE_FULL) {
                                supportsFace = true;
                                break;
                            }
                        }
                    }
                    int[] scenes = cc.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES);
                    if (scenes != null) {
                        for (int sc : scenes) {
                            if (sc == CaptureRequest.CONTROL_SCENE_MODE_FACE_PRIORITY) {
                                supportsFacePriorityScene = true;
                                break;
                            }
                        }
                    }
                    Range<Integer>[] ranges = cc.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
                    if (ranges != null) {
                        for (Range<Integer> r : ranges) {
                            if (r.getUpper() == 30 && r.getLower() >= 10 && r.getLower() <= 20) {
                                bestFpsRange = r;
                                break;
                            }
                        }
                        if (bestFpsRange == null && ranges.length > 0) bestFpsRange = ranges[0];
                    }
                    break;
                }
            }
        } catch (Exception e) {
            logger.error("FACE_TRACK", "CAMERA_CHARACTERISTICS_FAILED", e.getClass().getSimpleName());
            emitState(listener, "error", "读取前置摄像头失败。");
            return;
        }

        if (frontId == null || activeArray == null) {
            logger.error("FACE_TRACK", "Front camera not found", "");
            emitState(listener, "error", "未找到前置摄像头。");
            return;
        }
        if (!supportsFace) {
            logger.error("FACE_TRACK", "Hardware face detection unsupported on front camera", "");
            emitState(listener, "error", "当前设备前置摄像头不支持硬件人脸检测。");
            return;
        }

        final int myEpoch = ++epoch;
        active = true;
        lastPresent = false;
        lastSeenMs = 0L;
        lastEmitMs = 0L;
        lastCallbackMs = SystemClock.elapsedRealtime();
        emitState(listener, "waiting", "");

        final Rect sensorRect = activeArray;
        final int sensorOrientFinal = sensorOrientation;
        final Range<Integer> fpsRangeFinal = bestFpsRange;
        final boolean facePriorityFinal = supportsFacePriorityScene;
        Handler h = handler();

        ImageReader reader = ImageReader.newInstance(320, 240, ImageFormat.YUV_420_888, 3);
        dummyReader = reader;
        reader.setOnImageAvailableListener(r -> {
            Image img = null;
            try { img = r.acquireLatestImage(); } catch (Exception ignored) {}
            finally { if (img != null) img.close(); }
        }, h);

        // Detect a silent HAL stall and restart only the current capture.
        Runnable watchdog = new Runnable() {
            @Override public void run() {
                synchronized (FaceTrackController.this) {
                    if (!active || epoch != myEpoch || closed) return;
                    long stalledMs = SystemClock.elapsedRealtime() - lastCallbackMs;
                    if (stalledMs > 4000L) {
                        logger.warn("FACE_TRACK", "CAPTURE_STALLED", "attempt=" + autoRecoveryCount);
                        if (autoRecoveryCount++ < 2) {
                            stopInternal(false);
                            startInternal(listener);
                        } else {
                            endCapture(myEpoch, listener, "error", "前置摄像头流中断，请重新点击开启。");
                        }
                        return;
                    }
                    h.postDelayed(this, 2000L);
                }
            }
        };
        h.postDelayed(watchdog, 4000L);

        try {
            mgr.openCamera(frontId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice cam) {
                    synchronized (FaceTrackController.this) {
                        if (!active || epoch != myEpoch || closed) {
                            cam.close();
                            return;
                        }
                        device = cam;
                    }
                    try {
                        cam.createCaptureSession(Collections.singletonList(reader.getSurface()),
                                new CameraCaptureSession.StateCallback() {
                                    @Override public void onConfigured(CameraCaptureSession s) {
                                        synchronized (FaceTrackController.this) {
                                            if (!active || epoch != myEpoch || closed) {
                                                s.close();
                                                return;
                                            }
                                            session = s;
                                        }
                                        try {
                                            CaptureRequest.Builder req = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                            req.addTarget(reader.getSurface());
                                            req.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE);
                                            req.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                                            req.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO);
                                            if (facePriorityFinal) {
                                                req.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_USE_SCENE_MODE);
                                                req.set(CaptureRequest.CONTROL_SCENE_MODE, CaptureRequest.CONTROL_SCENE_MODE_FACE_PRIORITY);
                                            }
                                            if (fpsRangeFinal != null) {
                                                req.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRangeFinal);
                                            }
                                            s.setRepeatingRequest(req.build(), new CameraCaptureSession.CaptureCallback() {
                                                @Override public void onCaptureCompleted(CameraCaptureSession cs, CaptureRequest r, TotalCaptureResult result) {
                                                    if (!active || epoch != myEpoch || closed) return;
                                                    lastCallbackMs = SystemClock.elapsedRealtime();
                                                    handleFaces(result.get(CaptureResult.STATISTICS_FACES), sensorRect, sensorOrientFinal, listener);
                                                }
                                            }, h);
                                        } catch (Exception ex) {
                                            s.close();
                                            endCapture(myEpoch, listener, "error", "面部跟随启动失败。");
                                        }
                                    }
                                    @Override public void onConfigureFailed(CameraCaptureSession s) {
                                        s.close();
                                        endCapture(myEpoch, listener, "error", "面部跟随相机配置失败。");
                                    }
                                }, h);
                    } catch (Exception ex) {
                        cam.close();
                        endCapture(myEpoch, listener, "error", "面部跟随会话创建失败。");
                    }
                }
                @Override public void onDisconnected(CameraDevice cam) {
                    cam.close();
                    endCapture(myEpoch, listener, "off", "摄像头已断开");
                }
                @Override public void onError(CameraDevice cam, int error) {
                    cam.close();
                    endCapture(myEpoch, listener, "error", "前置摄像头忙碌（错误码 " + error + "）");
                }
            }, h);
        } catch (SecurityException se) {
            logger.warn("FACE_TRACK", "CAMERA_PERMISSION_DENIED", se.getClass().getSimpleName());
            stop();
            emitState(listener, "error", "摄像头权限未开启。");
        } catch (Exception ex) {
            logger.error("FACE_TRACK", "CAMERA_OPEN_FAILED", ex.getClass().getSimpleName());
            stop();
            emitState(listener, "error", "无法打开前置摄像头。");
        }
    }

    private void handleFaces(Face[] faces, Rect sensorRect, int sensorOrientation, Listener listener) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastEmitMs < 60L) return;

        Face best = null;
        long bestArea = 0L;
        if (faces != null) {
            for (Face f : faces) {
                if (f == null || f.getBounds() == null) continue;
                Rect b = f.getBounds();
                long area = (long) Math.max(0, b.width()) * Math.max(0, b.height());
                if (area > bestArea) {
                    bestArea = area;
                    best = f;
                }
            }
        }

        if (best != null && bestArea > 0) {
            lastSeenMs = now;
            lastEmitMs = now;
            Rect b = best.getBounds();
            float sw = Math.max(1f, sensorRect.width());
            float sh = Math.max(1f, sensorRect.height());
            float sx = (b.exactCenterX() - sensorRect.left) / sw;
            float sy = (b.exactCenterY() - sensorRect.top) / sh;
            float areaRatio = bestArea / (sw * sh);

            int rotDeg = computeFrontRotationDegrees(sensorOrientation);
            float dx, dy;
            if (rotDeg == 90) {
                dx = 1f - sy;
                dy = sx;
            } else if (rotDeg == 180) {
                dx = 1f - sx;
                dy = 1f - sy;
            } else if (rotDeg == 270) {
                dx = sy;
                dy = 1f - sx;
            } else {
                dx = sx;
                dy = sy;
            }
            float nx = clamp01(1f - dx);
            float ny = clamp01(dy);

            boolean justArrived = !lastPresent;
            lastPresent = true;
            JSONObject ev = new JSONObject();
            try {
                ev.put("state", "running");
                ev.put("present", true);
                ev.put("justArrived", justArrived);
                ev.put("x", Math.round(nx * 1000.0) / 1000.0);
                ev.put("y", Math.round(ny * 1000.0) / 1000.0);
                ev.put("area", Math.round(areaRatio * 1000.0) / 1000.0);
                ev.put("count", faces.length);
            } catch (Exception ignored) {}
            listener.onFace(ev);
        } else if (lastPresent && now - lastSeenMs > 2200L) {
            // Hold last gaze direction for 2.2s so brief side tilts or low light don't feel like dropout
            lastPresent = false;
            lastEmitMs = now;
            JSONObject ev = new JSONObject();
            try {
                ev.put("state", "waiting");
                ev.put("present", false);
            } catch (Exception ignored) {}
            listener.onFace(ev);
        }
    }

    private int computeFrontRotationDegrees(int sensorOrientation) {
        int displayDegrees = 90;
        try {
            WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            int rot = wm.getDefaultDisplay().getRotation();
            if (rot == Surface.ROTATION_0) displayDegrees = 0;
            else if (rot == Surface.ROTATION_90) displayDegrees = 90;
            else if (rot == Surface.ROTATION_180) displayDegrees = 180;
            else if (rot == Surface.ROTATION_270) displayDegrees = 270;
        } catch (Exception ignored) {}
        return (sensorOrientation + displayDegrees) % 360;
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private void emitState(Listener listener, String state, String message) {
        if (listener == null) return;
        JSONObject ev = new JSONObject();
        try {
            ev.put("state", state);
            ev.put("present", false);
            if (message != null && !message.isEmpty()) ev.put("message", message);
        } catch (Exception ignored) {}
        listener.onFace(ev);
    }

    synchronized void close() {
        closed = true;
        stop();
        if (camThread != null) {
            try { camThread.quitSafely(); } catch (Exception ignored) {}
            camThread = null;
            camHandler = null;
        }
    }
}
